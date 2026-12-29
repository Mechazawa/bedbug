package at.ioexception.mcaddon.client;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.mixin.ConnectScreenInvoker;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.pack.PackOrder;
import at.ioexception.mcaddon.pack.PackSet;
import at.ioexception.mcaddon.pack.ReceivedArchives;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.registry.AddonRegistry;
import at.ioexception.mcaddon.resource.AddonPacks;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.state.WorldAddonList;
import at.ioexception.mcaddon.sync.AddonManifest;
import at.ioexception.mcaddon.sync.Incoming;
import at.ioexception.mcaddon.sync.JoinRefusal;
import at.ioexception.mcaddon.sync.Transfer;
import at.ioexception.mcaddon.util.LangText;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * This client's visit to a server or to a saved world: its add-ons made the active set for the
 * length of the visit, and the home set (`ActiveAddons.home`) made active again once it ends.
 *
 * Every change to the registries and the active set is chained on one future that also waits for
 * the resource reload the change asked for, so no change overlaps a reload still reading the
 * registries, and a visit that ended before its turn came is dropped. The registries only grow: an
 * installed add-on the server lacks goes dormant for the visit and comes back when it ends.
 */
public final class AddonSession {
    /**
     * Seconds a development run waits between holding every archive and activating them, set by the
     * `mcaddon.slowJoin` property, which is how a join longer than the login's timers is tested.
     */
    private static final long SLOW_JOIN_SECONDS = FabricLoader.getInstance().isDevelopmentEnvironment()
        ? Long.getLong("mcaddon.slowJoin", 0L) : 0L;

    /** Client ticks a status stands before work that stops the client thread, so a frame shows it. */
    private static final int TICKS_TO_DRAW = 3;

    /** The ticks left until `drawn` completes. */
    private static int ticksToDraw;
    private static CompletableFuture<Void> drawn;

    private static CompletableFuture<Void> settled = CompletableFuture.completedFuture(null);

    /** The connection a transfer is under way on, and the transfer, or null between them. */
    private static volatile Visit current;
    private static volatile Incoming incoming;
    private static volatile boolean leaving;

    /** The answer to a login's question whether the add-ons are active, which only 1.20.1 asks. */
    private static volatile CompletableFuture<Transfer.Ready> readied = new CompletableFuture<>();

    /** Whether the active set is other than the installed one, which is what a leave puts back. */
    private static boolean visiting;

    /** Set while a world whose add-ons are now active opens again, so its open goes ahead. */
    private static boolean reopening;

    /**
     * A world asked to open while the client still held the last world's connection or server, run
     * by the client's tick once it holds neither.
     */
    private static Runnable openAfterLeaving;

    /** Add-ons installed while a world was open, and what is told once each is registered. */
    private static final List<Installed> WAITING = new ArrayList<>();

    private record Installed(AddonSet added, CompletableFuture<Void> registered) {
    }

    private AddonSession() {
    }

    /**
     * One connection's side of a transfer: where the client's answers go, and whether the
     * connection has ended.
     */
    private static final class Visit {
        private final java.util.function.Consumer<Transfer.Ready> answer;
        private volatile boolean closed;
        /** Set once every archive is held, after which the download has nothing more to tell. */
        private volatile boolean downloaded;

        Visit(java.util.function.Consumer<Transfer.Ready> answer) {
            this.answer = answer;
        }

        void close() {
            closed = true;
        }

        void ready(boolean ok, String reason) {
            if (!closed) answer.accept(new Transfer.Ready(ok, reason));
        }

        /** Turns the server down: it is sent the English, and the player reads it in their language. */
        void refuse(LangText reason) {
            if (closed) return;
            JoinRefusal.expect(reason);
            ready(false, reason.english());
        }
    }

    public static void register() {
        //? if >=1.21 {
        net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking.registerGlobalReceiver(
            at.ioexception.mcaddon.network.SyncChannels.Manifest.TYPE, (payload, context) -> {
                net.fabricmc.fabric.api.networking.v1.PacketSender sender = context.responseSender();
                Visit visit = new Visit(ready ->
                    sender.sendPacket(new at.ioexception.mcaddon.network.SyncChannels.Ready(ready)));
                current = visit;
                incoming = offered(payload.json(), visit, new Incoming.Link() {
                    @Override
                    public void want(List<Transfer.Wanted> wanted) {
                        sender.sendPacket(new at.ioexception.mcaddon.network.SyncChannels.Request(wanted));
                    }

                    @Override
                    public void acknowledge(Transfer.Wanted held) {
                        sender.sendPacket(new at.ioexception.mcaddon.network.SyncChannels.Acknowledged(held));
                    }

                    @Override
                    public void refuse(LangText reason) {
                        visit.refuse(reason);
                    }

                    @Override
                    public void progress(Incoming.Progress progress) {
                        PlatformClient.schedule(() -> {
                            if (!visit.closed && !visit.downloaded) downloading(progress);
                        });
                    }
                });
            });
        net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking.registerGlobalReceiver(
            at.ioexception.mcaddon.network.SyncChannels.Piece.TYPE, (payload, context) -> {
                Incoming receiving = incoming;
                if (receiving != null) receiving.accept(payload.piece());
            });
        net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationConnectionEvents.DISCONNECT
            .register((handler, client) -> ended());
        //?} else {
        /*// Each login query is answered: the manifest with the archives wanted, a piece as it arrives,
        // a heartbeat at once, and the question asked at the start once the add-ons are active.
        net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking.registerGlobalReceiver(
            at.ioexception.mcaddon.network.LoginChannels.MANIFEST, (client, handler, buffer, listeners) -> {
                CompletableFuture<net.minecraft.network.FriendlyByteBuf> answer = new CompletableFuture<>();
                CompletableFuture<Transfer.Ready> ready = new CompletableFuture<>();
                Visit visit = new Visit(ready::complete);
                current = visit;
                readied = ready;
                incoming = offered(at.ioexception.mcaddon.network.LoginChannels.manifest(buffer), visit,
                    new Incoming.Link() {
                        @Override
                        public void want(List<Transfer.Wanted> wanted) {
                            answer.complete(at.ioexception.mcaddon.network.LoginChannels.wanted(wanted));
                        }

                        @Override
                        public void acknowledge(Transfer.Wanted held) {
                        }

                        @Override
                        public void refuse(LangText reason) {
                            answer.complete(at.ioexception.mcaddon.network.LoginChannels.refused(reason.english()));
                            visit.refuse(reason);
                        }
                    });
                answer.complete(at.ioexception.mcaddon.network.LoginChannels.wanted(List.of()));
                return answer;
            });
        net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking.registerGlobalReceiver(
            at.ioexception.mcaddon.network.LoginChannels.PIECE, (client, handler, buffer, listeners) -> {
                Incoming receiving = incoming;
                if (receiving != null) receiving.accept(at.ioexception.mcaddon.network.LoginChannels.piece(buffer));
                return CompletableFuture.completedFuture(at.ioexception.mcaddon.network.LoginChannels.empty());
            });
        net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking.registerGlobalReceiver(
            at.ioexception.mcaddon.network.LoginChannels.READY, (client, handler, buffer, listeners) ->
                readied.thenApply(at.ioexception.mcaddon.network.LoginChannels::ready));
        net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking.registerGlobalReceiver(
            at.ioexception.mcaddon.network.LoginChannels.HEARTBEAT, (client, handler, buffer, listeners) ->
                CompletableFuture.completedFuture(at.ioexception.mcaddon.network.LoginChannels.empty()));
        net.fabricmc.fabric.api.client.networking.v1.ClientLoginConnectionEvents.DISCONNECT
            .register((handler, client) -> ended());
        *///?}
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT
            .register((handler, client) -> ended());
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (drawn != null && --ticksToDraw <= 0) {
                CompletableFuture<Void> shown = drawn;
                drawn = null;
                shown.complete(null);
            }
            if (client.getConnection() == null) {
                // A world opened again right after leaving one plays its own set, so the leave's
                // reload to the installed set is left to the open, which needs only one.
                if (openAfterLeaving == null) leaveIfEnded();
                registerWaiting();
                if (openAfterLeaving != null && !client.hasSingleplayerServer()) {
                    Runnable open = openAfterLeaving;
                    openAfterLeaving = null;
                    open.run();
                }
            }
        });
    }

    /**
     * The connection a transfer belonged to has ended, in whatever phase it was.
     *
     * This is raised on the network thread when a remote connection drops, and the client drops every
     * task queued for its thread as it takes the connection down, the stages of a resource reload
     * included. So the leave is noted here and taken by the client's own tick once the client holds
     * no connection any more.
     */
    private static void ended() {
        Visit visit = current;
        if (visit != null) visit.close();
        current = null;
        incoming = null;
        leaving = true;
    }

    /** Leaves once for every connection that ended, before anything that comes after it. */
    private static void leaveIfEnded() {
        if (!leaving) return;
        leaving = false;
        leave();
    }

    /**
     * Takes a server's manifest, fetches what it lacks, and once every archive is held makes the
     * server's add-ons active on the client thread.
     */
    private static Incoming offered(String json, Visit visit, Incoming.Link link) {
        AddonManifest manifest;
        try {
            manifest = AddonManifest.decode(json);
        } catch (IllegalArgumentException unreadable) {
            McAddon.LOGGER.warn("Could not read the server's add-on list: {}", unreadable.getMessage());
            visit.refuse(LangText.of("mcaddon.join.unreadable"));
            return null;
        }
        Incoming incoming = new Incoming(manifest, ReceivedArchives.inCache(), link,
            whole -> PlatformClient.schedule(() -> enter(whole, visit)));
        incoming.start(installedArchives(), freeSpace());
        return incoming;
    }

    /** Puts the home set back, once whatever change is under way has finished. */
    public static void leave() {
        settled = settled.thenCompose(ignored -> {
            if (!visiting) return CompletableFuture.<Void>completedFuture(null);
            visiting = false;
            ActiveAddons.activate(ActiveAddons.home());
            McAddon.LOGGER.info("Restored the installed add-on set.");
            return Minecraft.getInstance().reloadResourcePacks();
        }).exceptionally(AddonSession::failed);
    }

    /**
     * Holds back the opening of a saved world until its add-ons are active and the resources
     * reloaded for them, then runs `open` again. False when the world can open as it is.
     *
     * The resources have to be reloaded before the world loads, and the reload goes through the same
     * chain as a join's, so the two never overlap. A world whose list does not name every installed
     * add-on, or that has none, first shows the player its list, and opens once they have chosen,
     * unless `asksAboutNewcomers` is false and the world has a list: Re-Create copies the world, so
     * its list is not written and an add-on it does not name stays off, which Create World's own list
     * can turn on.
     */
    public static boolean holdOpen(Path world, boolean asksAboutNewcomers, Runnable open) {
        if (reopening) return false;
        // A disconnect drops the tasks queued for the client thread, a reload's stages among them, so
        // nothing is started until the world being left has let go.
        Minecraft client = Minecraft.getInstance();
        if (client.getConnection() != null || client.hasSingleplayerServer()) {
            openAfterLeaving = open;
            return true;
        }
        AddonSet installed = ActiveAddons.installed();
        Optional<WorldAddonList> saved = WorldAddonList.read(world);
        WorldAddonList list = saved.orElseGet(() -> new WorldAddonList(List.of()));
        Optional<WorldAddonList> asked = asksAboutNewcomers || saved.isEmpty()
            ? list.withNewcomers(installed) : Optional.empty();
        if (asked.isPresent()) {
            leaveIfEnded();
            registerWaiting();
            PlatformClient.setScreen(AddonsScreen.forFirstOpen(PlatformClient.currentScreen(), world, asked.get(),
                open));
            return true;
        }
        AddonSet set = list.resolve(installed);
        // The world's own set takes the place of the installed set a leave would put back, so a world
        // left and opened again activates and reloads once.
        leaving = false;
        registerWaiting();
        if (settled.isDone() && ActiveAddons.isActive(set)) return false;

        play(set).thenRun(() -> PlatformClient.schedule(() -> {
            reopening = true;
            try {
                open.run();
            } finally {
                reopening = false;
            }
        }));
        return true;
    }

    /**
     * Makes a world's add-ons active and reloads the resources for them, once whatever change is
     * under way has finished. A leave puts the home set back.
     */
    public static CompletableFuture<Void> play(AddonSet set) {
        leaveIfEnded();
        registerWaiting();
        settled = settled.thenCompose(ignored -> enterWorld(set)).exceptionally(AddonSession::failed);
        return settled;
    }

    /**
     * Registers add-ons the player installed while the game runs, once no world is open, because a
     * single player world's server reads the registries from a thread of its own. The future
     * completes once they are registered and, where they are played at once, the resources reloaded.
     */
    public static CompletableFuture<Void> install(AddonSet added) {
        Installed installed = new Installed(added, new CompletableFuture<>());
        WAITING.add(installed);
        registerWaiting();
        return installed.registered();
    }

    /** The add-ons installed while this world is open, which register once it closes. */
    public static List<ConvertedPack> waiting() {
        return WAITING.stream().flatMap(one -> one.added().converted().stream()).toList();
    }

    private static void registerWaiting() {
        Minecraft client = Minecraft.getInstance();
        if (WAITING.isEmpty() || client.getConnection() != null || client.hasSingleplayerServer()) return;
        List<Installed> taken = List.copyOf(WAITING);
        WAITING.clear();
        settled = settled.thenCompose(ignored -> register(taken)).exceptionally(AddonSession::failed);
    }

    private static CompletableFuture<Void> register(List<Installed> taken) {
        CompletableFuture<Void> reloaded;
        try {
            boolean played = false;
            for (Installed one : taken) {
                played |= ActiveAddons.add(one.added());
                at.ioexception.mcaddon.registry.AddonWorldgen.register(one.added().converted());
                at.ioexception.mcaddon.registry.AddonSpawns.register(one.added());
                AddonPacks.reportFunctionLines(one.added());
                McAddon.LOGGER.info("Installed {} add-ons.", one.added().converted().size());
            }
            reloaded = played ? Minecraft.getInstance().reloadResourcePacks() : CompletableFuture.completedFuture(null);
        } catch (RuntimeException failure) {
            reloaded = CompletableFuture.failedFuture(failure);
        }
        return reloaded.whenComplete((ignored, failure) -> taken.forEach(one -> {
            if (failure == null) {
                one.registered().complete(null);
            } else {
                one.registered().completeExceptionally(failure);
            }
        }));
    }

    private static CompletableFuture<Void> enterWorld(AddonSet set) {
        if (ActiveAddons.isActive(set)) return CompletableFuture.completedFuture(null);
        ActiveAddons.activate(set);
        visiting = !ActiveAddons.isActive(ActiveAddons.home());
        McAddon.LOGGER.info("Activated the world's add-on set of {} add-ons.", set.converted().size());
        return Minecraft.getInstance().reloadResourcePacks();
    }

    private static void enter(AddonManifest manifest, Visit visit) {
        visit.downloaded = true;
        leaveIfEnded();
        if (SLOW_JOIN_SECONDS > 0) {
            McAddon.LOGGER.info("Waiting {} seconds before activating the server's add-ons.", SLOW_JOIN_SECONDS);
            settled = settled.thenCompose(ignored -> CompletableFuture.runAsync(() -> { },
                CompletableFuture.delayedExecutor(SLOW_JOIN_SECONDS, TimeUnit.SECONDS, Minecraft.getInstance())));
        }
        settled = settled.thenCompose(ignored -> activate(manifest, visit)).exceptionally(failure -> {
            visit.refuse(LangText.of("mcaddon.join.not_loaded"));
            return failed(failure);
        });
    }

    private static CompletableFuture<Void> activate(AddonManifest manifest, Visit visit) {
        CompletableFuture<Void> nothing = CompletableFuture.completedFuture(null);
        if (visit.closed) return nothing;
        // A world opened to LAN shares its add-ons with the server inside it, which the host never
        // changes; its own player is not sent a manifest, and this keeps it that way.
        if (Minecraft.getInstance().hasSingleplayerServer()) {
            visit.ready(true, "");
            return nothing;
        }
        Set<String> wanted = manifest.entries().stream().filter(AddonManifest.Entry::active)
            .map(AddonManifest.Entry::sha256).collect(Collectors.toSet());
        List<BedrockPack> current = ActiveAddons.active().packs().packs();
        Set<String> registered = AddonRegistry.archives().keySet();
        // An entry served as not active that this client registered already, such as an add-on Bedbug
        // carries, asks for nothing to be registered or played.
        if (manifest.entries().stream().allMatch(entry -> entry.active() || registered.contains(entry.sha256()))
            && current.stream().allMatch(pack -> pack.archive() != null)
            && wanted.equals(current.stream().map(BedrockPack::archive).collect(Collectors.toSet()))) {
            // The client registered these archives with its own reading of them, already parsed.
            Optional<LangText> refused = refusal(manifest, read(manifest));
            if (refused.isPresent()) {
                visit.refuse(refused.get());
            } else {
                visit.ready(true, "");
            }
            return nothing;
        }

        status(Component.translatable("mcaddon.join.converting"));
        ticksToDraw = TICKS_TO_DRAW;
        drawn = new CompletableFuture<>();
        return drawn.thenCompose(ignored -> {
            if (visit.closed) return nothing;
            Map<AddonManifest.Entry, Archive> archives = read(manifest);
            Optional<LangText> refused = refusal(manifest, archives);
            if (refused.isPresent()) {
                visit.refuse(refused.get());
                return nothing;
            }
            return replace(archives, visit, wanted.size());
        });
    }

    private static Map<AddonManifest.Entry, Archive> read(AddonManifest manifest) {
        Map<AddonManifest.Entry, Archive> archives = new LinkedHashMap<>();
        manifest.entries().forEach(entry -> archives.put(entry, Archive.read(entry)));
        return archives;
    }

    /**
     * Why the client turns these archives down before it registers anything: one it could not read,
     * or one whose objects it reads into other registry entries than the server did.
     */
    private static Optional<LangText> refusal(AddonManifest manifest, Map<AddonManifest.Entry, Archive> archives) {
        return archives.entrySet().stream()
            .flatMap(archive -> (archive.getValue().packs().isEmpty()
                ? Optional.of(LangText.of("mcaddon.join.unread", archive.getKey().name(),
                    archive.getValue().problems().stream().map(LangText::english).collect(Collectors.joining(" "))))
                : archive.getKey().builtOtherwise(
                    AddonRegistry.syncedDigest(new PackSet(archive.getValue().packs(), List.of())),
                    manifest.modVersion(), McAddon.VERSION)).stream())
            .findFirst();
    }

    private static CompletableFuture<Void> replace(Map<AddonManifest.Entry, Archive> archives, Visit visit,
        int count) {
        CompletableFuture<Void> nothing = CompletableFuture.completedFuture(null);
        if (visit.closed) return nothing;
        PackSet active = packsOf(archives, true);
        PackSet dormant = packsOf(archives, false);
        List<BedrockPack> every = new ArrayList<>(active.packs());
        every.addAll(dormant.packs());
        PackSet served = new PackSet(every, List.of());
        String clash = AddonRegistry.conflict(served).orElse(null);
        if (clash != null) {
            visit.refuse(AddonRegistry.inTheWay(served, ActiveAddons.installed().packs())
                .map(file -> LangText.of("mcaddon.join.reshaped.installed", clash, file))
                .orElseGet(() -> LangText.of("mcaddon.join.reshaped.joined", clash)));
            return nothing;
        }

        if (!dormant.packs().isEmpty()) AddonRegistry.ensureRegistered(AddonPacks.convert(dormant));
        AddonSet set = AddonPacks.convert(active);
        if (ActiveAddons.isActive(set)) {
            visit.ready(true, "");
            return nothing;
        }
        visiting = true;
        status(Component.translatable("mcaddon.join.loading"));
        ActiveAddons.activate(set);
        McAddon.LOGGER.info("Activated the server's add-on set of {} add-ons.", count);
        return Minecraft.getInstance().reloadResourcePacks().thenRun(() -> visit.ready(true, ""));
    }

    private static void downloading(Incoming.Progress progress) {
        status(Component.translatable("mcaddon.join.downloading", progress.done(), progress.count(),
            AddonManifest.wholeMegabytes(progress.held()), AddonManifest.wholeMegabytes(progress.size())));
    }

    /** Writes on the connecting screen what the join is doing, where that screen is up. */
    private static void status(Component status) {
        if (PlatformClient.currentScreen() instanceof ConnectScreen screen) {
            ((ConnectScreenInvoker) screen).mcaddon$updateStatus(status);
        }
    }

    /** The packs inside the archives of one kind, in the order they load. */
    private static PackSet packsOf(Map<AddonManifest.Entry, Archive> archives, boolean active) {
        List<Archive> kind = archives.entrySet().stream().filter(archive -> archive.getKey().active() == active)
            .map(Map.Entry::getValue).toList();
        List<LangText> problems = new ArrayList<>(kind.stream()
            .flatMap(archive -> archive.problems().stream()).toList());
        return PackOrder.sort(kind.stream().flatMap(archive -> archive.packs().stream()).toList(), problems);
    }

    /** The packs inside one of the manifest's archives and what reading them found. */
    private record Archive(List<BedrockPack> packs, List<LangText> problems) {
        /** Reads the installed copy where there is one, else the one the server sent. */
        static Archive read(AddonManifest.Entry entry) {
            List<BedrockPack> installed = ActiveAddons.installed().packs().packs().stream()
                .filter(pack -> entry.sha256().equals(pack.archive()))
                .toList();
            if (!installed.isEmpty()) return new Archive(installed, List.of());
            List<LangText> problems = new ArrayList<>();
            List<BedrockPack> packs;
            try {
                packs = ReceivedArchives.inCache().read(entry.sha256(), entry.name(), problems);
            } catch (IOException failure) {
                McAddon.LOGGER.warn("Could not read the server's copy of {}.", entry.name(), failure);
                problems.add(LangText.of("mcaddon.join.unread_cause", failure.toString()));
                packs = List.of();
            }
            problems.forEach(problem -> McAddon.LOGGER.warn("The server's add-ons: {}", problem.english()));
            return new Archive(packs, problems);
        }
    }

    private static Set<String> installedArchives() {
        return ActiveAddons.installed().packs().packs().stream().map(BedrockPack::archive)
            .filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private static long freeSpace() {
        try {
            Files.createDirectories(McAddonPaths.cache());
            return Files.getFileStore(McAddonPaths.cache()).getUsableSpace();
        } catch (IOException unreadable) {
            return Long.MAX_VALUE;
        }
    }

    private static Void failed(Throwable failure) {
        McAddon.LOGGER.error("Could not change the active add-ons.", failure);
        return null;
    }
}
