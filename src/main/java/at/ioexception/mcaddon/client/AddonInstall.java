package at.ioexception.mcaddon.client;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.screen.AddonDropScreen;
import at.ioexception.mcaddon.pack.Archives;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.pack.PackDiscovery;
import at.ioexception.mcaddon.pack.PackOrder;
import at.ioexception.mcaddon.pack.PackSet;
import at.ioexception.mcaddon.pack.PendingUpdates;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonPacks;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.resource.DroppedAddon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Add-ons dropped onto the game window: read, shown to the player, and once confirmed copied into
 * `addons/`, converted and registered.
 *
 * Reading and converting run on a thread of their own behind a progress screen. Registering is left
 * to {@link AddonSession#install}, which waits for a moment no world is open. A client playing on
 * another player's server takes the add-ons that server hands it, so a drop there is refused.
 */
public final class AddonInstall {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(work -> {
        Thread thread = new Thread(work, "Bedbug add-on install");
        thread.setDaemon(true);
        return thread;
    });

    private AddonInstall() {
    }

    /**
     * One add-on as it came out of the install, and what became of it.
     *
     * @param became the add-on's verdict, or {@link DroppedAddon.Verdict#REFUSED} where the install failed
     */
    public record Result(DroppedAddon addon, Component outcome, DroppedAddon.Verdict became) {
        /** Whether the add-on is installed and registered, so a world's list can turn it on. */
        public boolean playable() {
            return became == DroppedAddon.Verdict.NEW;
        }
    }

    /**
     * What came out of an install: a result per add-on, and the open single player world, or null,
     * which plays a new add-on only once its own list turns it on.
     */
    public record Outcome(List<Result> results, Path world) {
        public Set<UUID> playable() {
            Set<UUID> uuids = new HashSet<>();
            results.stream().filter(Result::playable).forEach(result -> uuids.add(result.addon().uuid()));
            return uuids;
        }
    }

    /** Reads what was dropped and asks the player what to install, coming back to `back`. */
    public static void drop(Screen back, List<Path> files) {
        Minecraft client = Minecraft.getInstance();
        if (client.getConnection() != null && !client.hasSingleplayerServer()) {
            PlatformClient.setScreen(new AlertScreen(() -> PlatformClient.setScreen(back),
                Component.translatable("mcaddon.drop.title"), Component.translatable("mcaddon.drop.on_server")));
            return;
        }
        ProgressScreen progress = new ProgressScreen(false);
        PlatformClient.setScreen(progress);
        progress.progressStartNoAbort(Component.translatable("mcaddon.drop.reading"));
        CompletableFuture.supplyAsync(() -> DroppedAddon.read(files), WORKER).whenComplete((read, failure) ->
            PlatformClient.schedule(() -> PlatformClient.setScreen(failure == null ? AddonDropScreen.confirm(back, read)
                : failed(back, failure))));
    }

    /** Installs every add-on of `dropped` whose verdict allows it, then shows what became of each. */
    public static void install(Screen back, List<DroppedAddon> dropped) {
        ProgressScreen progress = new ProgressScreen(false);
        PlatformClient.setScreen(progress);
        progress.progressStartNoAbort(Component.translatable("mcaddon.drop.installing"));
        Consumer<Component> stage = text -> PlatformClient.schedule(() -> progress.progressStage(text));
        AddonSet installed = ActiveAddons.installed();
        Path world = openWorld();

        CompletableFuture.supplyAsync(() -> place(dropped, installed, stage), WORKER)
            .thenComposeAsync(placed -> register(placed, world), PlatformClient::schedule)
            .whenComplete((outcome, failure) -> PlatformClient.schedule(() -> PlatformClient.setScreen(failure == null
                ? AddonDropScreen.outcome(back, outcome) : failed(back, failure))));
    }

    /** What the copying and the conversion left: a line per add-on, and the add-ons to register. */
    private record Placed(List<DroppedAddon> converted, AddonSet added, List<Result> others) {
    }

    /** Copies each add-on into place and converts the new ones beside the installed set. */
    private static Placed place(List<DroppedAddon> dropped, AddonSet installed, Consumer<Component> stage) {
        List<Result> others = new ArrayList<>();
        List<DroppedAddon> fresh = new ArrayList<>();
        List<Path> copies = new ArrayList<>();
        List<BedrockPack> packs = new ArrayList<>();
        // The updates of one drop are queued together, as each may take the place of one waiting update.
        List<DroppedAddon> updates = dropped.stream()
            .filter(addon -> addon.verdict() == DroppedAddon.Verdict.UPDATE).toList();
        if (!updates.isEmpty()) {
            stage.accept(Component.translatable("mcaddon.drop.copying", updates.stream().map(DroppedAddon::title)
                .collect(java.util.stream.Collectors.joining(", "))));
            try {
                PendingUpdates.stage(McAddonPaths.cache(), updates.stream()
                    .map(addon -> new PendingUpdates.Update(addon.source(), addon.replaces())).toList());
                updates.forEach(addon -> others.add(new Result(addon,
                    Component.translatable("mcaddon.drop.done.update"), addon.verdict())));
            } catch (IOException | RuntimeException failure) {
                McAddon.LOGGER.error("Could not queue the dropped updates.", failure);
                updates.forEach(addon -> others.add(new Result(addon, Component.translatable(
                    "mcaddon.drop.done.failed", String.valueOf(failure.getMessage())), DroppedAddon.Verdict.REFUSED)));
            }
        }
        for (DroppedAddon addon : dropped) {
            if (addon.verdict() == DroppedAddon.Verdict.REFUSED) {
                others.add(new Result(addon, addon.message(), DroppedAddon.Verdict.REFUSED));
                continue;
            }
            if (addon.verdict() == DroppedAddon.Verdict.UPDATE) continue;
            stage.accept(Component.translatable("mcaddon.drop.copying", addon.title()));
            try {
                Path copy = addon.install();
                if (addon.verdict() == DroppedAddon.Verdict.NEW) {
                    copies.add(copy);
                    packs.addAll(PackDiscovery.read(copy, addon.name(), new ArrayList<>()));
                    fresh.add(addon);
                } else {
                    others.add(new Result(addon, Component.translatable("mcaddon.drop.done.after_restart",
                        McAddonPaths.shown(McAddonPaths.addons())), addon.verdict()));
                }
            } catch (IOException | RuntimeException failure) {
                McAddon.LOGGER.error("Could not install {}.", addon.source(), failure);
                others.add(new Result(addon, Component.translatable("mcaddon.drop.done.failed",
                    String.valueOf(failure.getMessage())), DroppedAddon.Verdict.REFUSED));
            }
        }
        if (fresh.isEmpty()) return new Placed(List.of(), null, others);

        stage.accept(Component.translatable("mcaddon.drop.converting", fresh.stream().map(DroppedAddon::title)
            .collect(java.util.stream.Collectors.joining(", "))));
        try {
            return new Placed(fresh, AddonPacks.convertBeside(installed, beside(installed, packs)), others);
        } catch (RuntimeException failure) {
            McAddon.LOGGER.error("Could not convert the dropped add-ons.", failure);
            copies.forEach(AddonInstall::remove);
            fresh.forEach(addon -> others.add(new Result(addon, Component.translatable("mcaddon.drop.done.failed",
                String.valueOf(failure.getMessage())), DroppedAddon.Verdict.REFUSED)));
            return new Placed(List.of(), null, others);
        }
    }

    /**
     * The packs added, in the order the dependency sort gives them among every installed pack, with
     * the problems found that the installed set did not have already.
     */
    private static PackSet beside(AddonSet installed, List<BedrockPack> added) {
        List<BedrockPack> every = new ArrayList<>(installed.packs().packs());
        every.addAll(added);
        PackSet sorted = PackOrder.sort(every, new ArrayList<>());
        return new PackSet(sorted.packs().stream().filter(added::contains).toList(),
            sorted.problems().stream().filter(problem -> !installed.packs().problems().contains(problem)).toList());
    }

    /** Hands the new add-ons to the session, which registers them once no world is open. */
    private static CompletableFuture<Outcome> register(Placed placed, Path world) {
        List<Result> results = new ArrayList<>(placed.others());
        if (placed.added() == null) return CompletableFuture.completedFuture(new Outcome(results, world));

        CompletableFuture<Void> registered = AddonSession.install(placed.added());
        Component outcome = Component.translatable(world == null ? "mcaddon.drop.done.new"
            : "mcaddon.drop.done.new_in_world");
        placed.converted().forEach(addon -> results.add(new Result(addon, outcome, DroppedAddon.Verdict.NEW)));
        // A world that is open lets the add-on wait for it to close, so the player is told now.
        return world == null ? registered.thenApply(ignored -> new Outcome(results, null))
            : CompletableFuture.completedFuture(new Outcome(results, world));
    }

    /** The folder of the single player world this client has open, or null. */
    private static Path openWorld() {
        Minecraft client = Minecraft.getInstance();
        return client.hasSingleplayerServer() ? client.getSingleplayerServer().getWorldPath(LevelResource.ROOT) : null;
    }

    private static void remove(Path copy) {
        try {
            Archives.delete(copy);
        } catch (IOException failure) {
            McAddon.LOGGER.error("Could not remove {}.", copy, failure);
        }
    }

    /** The screen for a failure, named by its cause: the wrappers a future and a stream put round it say nothing. */
    private static Screen failed(Screen back, Throwable failure) {
        McAddon.LOGGER.error("Could not install the dropped add-ons.", failure);
        Throwable cause = failure;
        while ((cause instanceof CompletionException || cause instanceof UncheckedIOException)
            && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return new AlertScreen(() -> PlatformClient.setScreen(back), Component.translatable("mcaddon.drop.title"),
            Component.translatable("mcaddon.drop.done.failed", String.valueOf(cause.getMessage())));
    }
}
