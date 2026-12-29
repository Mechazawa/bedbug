package at.ioexception.mcaddon.client.download;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.download.DownloadProgress.Phase;
import at.ioexception.mcaddon.client.screen.DownloadProgressScreen;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.resource.AddonPacks;
import at.ioexception.mcaddon.resource.BlockMaterials;
import at.ioexception.mcaddon.resource.DefaultVisuals;
import at.ioexception.mcaddon.resource.DownloadFailure;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import at.ioexception.mcaddon.client.render.OptionChoice;
import at.ioexception.mcaddon.client.render.PackNeed;
import at.ioexception.mcaddon.client.render.VibrantOptions;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;

/**
 * Mojang's files Bedbug fetches from Mojang's public `bedrock-samples` repository on GitHub, as it
 * may ship none of them: the water, sky, lighting, colour grading and fog files Vibrant Visuals is
 * drawn with, and the block materials the Bedbug Vibrant shader pack lights the game's own blocks
 * with. Each has an option, off until the player agrees ({@link DownloadConsent}). Nothing is sent
 * while an option is off. Its progress shows in a toast and in the option's tooltip.
 */
public enum MojangDownload {
    VISUALS("bedrockDefaults") {
        private final DefaultVisuals listed = DefaultVisuals.listed();

        @Override
        public long size() {
            return listed.size();
        }

        @Override
        void fetch(HttpClient client) throws IOException {
            Path folder = listed.folder(McAddonPaths.cache());
            if (listed.missing(folder).isEmpty()) {
                McAddon.LOGGER.info("Using Bedrock's default visuals from {}.", McAddonPaths.shown(folder));
                return;
            }
            URI base = source().map(source -> source.resolve("raw/")).orElse(DefaultVisuals.SOURCE);
            started(listed.size() - listed.missing(folder).stream().mapToLong(DefaultVisuals.Listed::size).sum());
            listed.fetch(folder, base, address -> {
                try (InputStream body = open(client, address)) {
                    return body.readAllBytes();
                }
            }, this::advanced);
            downloaded();
        }

        @Override
        void use() {
            at.ioexception.mcaddon.client.render.VibrantSettings.refresh();
        }

        @Override
        Component finished() {
            return Component.translatable(at.ioexception.mcaddon.client.render.GraphicsMode.vibrant()
                ? "mcaddon.download.done" : "mcaddon.download.doneClassic");
        }

        /** The folder Bedrock's resource pack was fetched into, or null while it is not there to use. */
        @Override
        public Path held() {
            return ready() ? DefaultVisuals.resourcePack(listed.folder(McAddonPaths.cache())) : null;
        }
    },
    MATERIALS("blockMaterials") {
        private final BlockMaterials listed = BlockMaterials.listed();
        /** The converted pack the resources were last offered, or null for none. */
        private volatile Path offered;

        @Override
        public long size() {
            return listed.archiveBytes();
        }

        @Override
        void fetch(HttpClient client) throws IOException {
            Path folder = listed.folder(McAddonPaths.cache());
            if (listed.missing(folder).isEmpty()) {
                McAddon.LOGGER.info("Using Bedrock's block materials from {}.", McAddonPaths.shown(folder));
            } else {
                URI address = source().map(source -> source.resolve("zip/" + listed.commit()))
                    .orElse(listed.source());
                started(0);
                try (InputStream archive = open(client, address)) {
                    listed.fetch(folder, archive, this::advanced);
                }
                downloaded();
            }
            if (stopped()) return;
            progress = DownloadProgress.of(Phase.CONVERTING);
            changed();
            listed.convert(folder, MojangDownload::javaTexture, MojangDownload::javaParticle);
        }

        @Override
        void use() {
        }

        @Override
        Component finished() {
            return Component.translatable(waiting() ? "mcaddon.download.doneReload" : "mcaddon.download.done");
        }

        @Override
        public Path held() {
            return option.get() ? listed.converted(listed.folder(McAddonPaths.cache())) : null;
        }

        @Override
        Path offer() {
            offered = held();
            return offered;
        }

        /** Whether the resources hold another pack than the one to use, or one where none is to be used. */
        private boolean waiting() {
            return !java.util.Objects.equals(held(), offered);
        }

        /**
         * Reloads the resources once they hold another pack than the one to use and the title screen is
         * up with nothing loading, so the reload breaks into no screen the player uses and no world that
         * is loading. In a world the pack enters with the next reload the game makes, or when the player
         * presses Done on the download screen.
         */
        @Override
        void tick(Minecraft client) {
            if (!waiting() || client.level != null || PlatformClient.overlay(client) != null
                || !(PlatformClient.currentScreen() instanceof TitleScreen)) {
                return;
            }
            apply(client);
        }

        @Override
        public void apply(Minecraft client) {
            if (waiting()) client.reloadResourcePacks();
        }

        /** Turned off, the materials leave the resources at once, wherever the player is. */
        @Override
        void stoppedUsing() {
            Minecraft.getInstance().execute(() -> apply(Minecraft.getInstance()));
        }
    };

    /** A source serving the repository's files under `raw/` and its archives under `zip/`, in a development run. */
    static final String SOURCE_PROPERTY = "mcaddon.downloadSource";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    /** The least time between two toasts showing progress, in nanoseconds. */
    private static final long TOAST_EVERY = 250_000_000L;

    public final String optionName;
    public final OptionInstance<Boolean> option;
    private final SystemToast.SystemToastId toast = new SystemToast.SystemToastId(5000L);
    volatile DownloadProgress progress = DownloadProgress.of(Phase.OFF);
    /** The download thread each thread works for. */
    private static final InheritableThreadLocal<Thread> RUN = new InheritableThreadLocal<>();

    /** The thread fetching for the option now, or null while none does. A thread it no longer names stops. */
    private volatile Thread running;
    private boolean agreeing;
    /** Whether the running thread fetched anything, which is when the player is told it finished. */
    private volatile boolean fetched;
    private long toastAt;

    MojangDownload(String optionName) {
        this.optionName = optionName;
        this.option = OptionChoice.toggle(key(),
            value -> Tooltip.create(PackNeed.VIBRANT_MODE.describe(describe())), false, this::chosen);
    }

    /** The total bytes fetched. */
    public abstract long size();

    /** Fetches what the cache lacks and makes it ready, on the download's own thread. */
    abstract void fetch(HttpClient client) throws IOException;

    /** Puts what is held to use, or stops using it, on the client thread. */
    abstract void use();

    /** What a download does on each client tick. */
    void tick(Minecraft client) {
    }

    /** What this download put in place, or null while there is nothing to use. */
    public abstract Path held();

    /** The toast's line once the download finished, saying whether what it fetched is used yet. */
    abstract Component finished();

    /** What is handed to the resources as they reload. */
    Path offer() {
        return held();
    }

    /** What a download does once the player turned it off. */
    void stoppedUsing() {
    }

    public String key() {
        return "options.mcaddon." + optionName;
    }

    public DownloadProgress progress() {
        return progress;
    }

    public static void register() {
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> Arrays.stream(values()).forEach(MojangDownload::start));
        ClientTickEvents.END_CLIENT_TICK.register(client -> Arrays.stream(values())
            .forEach(download -> download.tick(client)));
        AddonPacks.lowestResources(MATERIALS::offer);
    }

    /** Turns the option on and starts, the player having agreed. */
    public void agree() {
        agreeing = true;
        option.set(true);
        agreeing = false;
        start();
    }

    /** Turns the option off without asking, the player having declined. */
    public void decline() {
        option.set(false);
    }

    /** The option's tooltip: what it fetches, then where the download stands. */
    public Component describe() {
        DownloadProgress now = progress;
        Component state = now.phase() == Phase.FAILED
            ? Component.translatable("mcaddon.download.failed", now.reason()) : state();
        return Component.translatable(key() + ".tooltip").append("\n\n").append(state);
    }

    /** What the download is called on the screens and toasts that show it. */
    public Component title() {
        return Component.translatable("mcaddon.download." + optionName);
    }

    /** Where the download stands, in one line. */
    public Component state() {
        DownloadProgress now = progress;
        return switch (now.phase()) {
            case OFF -> Component.translatable("mcaddon.download.off");
            case CHECKING -> Component.translatable("mcaddon.download.checking");
            case DOWNLOADING -> downloading(now);
            case CONVERTING -> Component.translatable("mcaddon.download.converting");
            case DONE -> Component.translatable("mcaddon.download.finished");
            case FAILED -> now.reason();
        };
    }

    /** The megabytes held of all, the speed and the time left once a speed is known, and the share. */
    private static Component downloading(DownloadProgress now) {
        Object[] shown = now.shown();
        if (now.bytesPerSecond() <= 0) {
            return Component.translatable("mcaddon.download.progressStarting", shown[0], shown[1], shown[3]);
        }
        long left = now.secondsLeft();
        if (left < 0) return Component.translatable("mcaddon.download.progress", shown);
        Component time = left < 60 ? Component.translatable("mcaddon.download.secondsLeft", left)
            : Component.translatable("mcaddon.download.minutesLeft", (left + 59) / 60);
        return Component.translatable("mcaddon.download.progressLeft", shown[0], shown[1], shown[2], shown[3], time);
    }

    /** Whether the download is checking, fetching or converting now. */
    public boolean running() {
        Phase phase = progress.phase();
        return phase == Phase.CHECKING || phase == Phase.DOWNLOADING || phase == Phase.CONVERTING;
    }

    public static boolean anyRunning() {
        return Arrays.stream(values()).anyMatch(MojangDownload::running);
    }

    public static boolean anyFailed() {
        return Arrays.stream(values()).anyMatch(MojangDownload::failed);
    }

    /** Puts what was fetched to use at once, the player having asked for it. */
    public void apply(Minecraft client) {
    }

    /** Starts the download where the option is on and none runs; a failed one starts again. */
    public synchronized void start() {
        if (!option.get()) {
            progress = DownloadProgress.of(Phase.OFF);
            return;
        }
        if (running != null && running.isAlive()) return;
        progress = DownloadProgress.of(Phase.CHECKING);
        Thread thread = new Thread(this::work, "Bedbug download " + optionName);
        thread.setDaemon(true);
        running = thread;
        thread.start();
    }

    /**
     * Whether the run the asking thread works for is no longer the one fetching for the option. The
     * threads a fetch starts to read several files at once inherit the run they work for.
     */
    boolean stopped() {
        return RUN.get() != running;
    }

    public boolean failed() {
        return progress.phase() == Phase.FAILED;
    }

    boolean ready() {
        return option.get() && progress.phase() == Phase.DONE;
    }

    private synchronized void chosen(boolean on) {
        if (!on) {
            // A thread waiting on the network is woken, and stops on its own once it sees it is not running.
            if (running != null) running.interrupt();
            running = null;
            progress = DownloadProgress.of(Phase.OFF);
            changed();
            stoppedUsing();
            return;
        }
        if (!agreeing) DownloadConsent.askFor(this);
    }

    private void work() {
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL).build()) {
            RUN.set(Thread.currentThread());
            fetched = false;
            fetch(client);
            if (stopped()) return;
            progress = DownloadProgress.of(Phase.DONE);
            changed();
            Minecraft.getInstance().execute(() -> {
                use();
                if (fetched) toast(finished(), true);
            });
        } catch (IOException | RuntimeException failure) {
            if (stopped()) return;
            McAddon.LOGGER.warn("Could not download {}.", optionName, failure);
            Component reason = DownloadFailure.describe(failure);
            progress = DownloadProgress.failed(reason);
            changed();
            toast(Component.translatable("mcaddon.download.failed", reason), true);
        }
    }

    void started(long held) {
        if (stopped()) return;
        progress = DownloadProgress.started(held, size(), System.nanoTime());
        changed();
        toast(state(), true);
    }

    void advanced(long held) {
        if (stopped()) throw new java.io.UncheckedIOException(new IOException("stopped"));
        progress = progress.advanced(held, System.nanoTime());
        toast(state(), false);
    }

    void downloaded() {
        McAddon.LOGGER.info("Downloaded {} ({} MB) from Mojang's bedrock-samples.", optionName,
            DownloadProgress.megabytes(progress.held()));
        fetched = true;
    }

    /** A request for one address, with a User-Agent naming Bedbug and nothing of the player. */
    InputStream open(HttpClient client, URI address) throws IOException {
        if (stopped()) throw new IOException("stopped");
        HttpRequest request = HttpRequest.newBuilder(address).timeout(TIMEOUT)
            .header("User-Agent", "Bedbug/" + McAddon.VERSION).GET().build();
        String host = address.getHost();
        try {
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                response.body().close();
                throw DownloadFailure.status(host, response.statusCode());
            }
            return new FilterInputStream(response.body()) {
                @Override
                public int read(byte[] into, int offset, int length) throws IOException {
                    if (stopped()) throw new IOException("stopped");
                    try {
                        return super.read(into, offset, length);
                    } catch (IOException broken) {
                        throw DownloadFailure.lost(host, broken);
                    }
                }
            };
        } catch (DownloadFailure known) {
            throw known;
        } catch (java.net.http.HttpConnectTimeoutException unreachable) {
            throw DownloadFailure.connection(host, unreachable);
        } catch (java.net.http.HttpTimeoutException slow) {
            throw DownloadFailure.slow(host, slow);
        } catch (IOException unreachable) {
            throw DownloadFailure.connection(host, unreachable);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("stopped", interrupted);
        }
    }

    /** The source a development run names in place of GitHub, for tests. */
    static java.util.Optional<URI> source() {
        String named = System.getProperty(SOURCE_PROPERTY);
        return named == null || !FabricLoader.getInstance().isDevelopmentEnvironment()
            ? java.util.Optional.empty() : java.util.Optional.of(URI.create(named.endsWith("/") ? named : named + "/"));
    }

    /** Shows the download's state in a toast, which only a player who left the progress screen sees. */
    private void toast(Component line, boolean always) {
        long now = System.nanoTime();
        if (!always && now - toastAt < TOAST_EVERY) return;
        toastAt = now;
        Minecraft.getInstance().execute(() -> {
            if (PlatformClient.currentScreen() instanceof DownloadProgressScreen) return;
            SystemToast.addOrUpdate(PlatformClient.toasts(Minecraft.getInstance()), toast, title(), line);
        });
    }

    void changed() {
        Minecraft.getInstance().execute(() -> {
            use();
            VibrantOptions.refreshScreen();
        });
    }

    private static BufferedImage javaParticle(String name) {
        var resource = PlatformClient.gameResource(Minecraft.getInstance(),
            Platform.id("minecraft", "textures/particle/" + name + ".png"));
        if (resource == null) return null;
        try (InputStream stream = resource.get()) {
            return ImageIO.read(stream);
        } catch (IOException unreadable) {
            return null;
        }
    }

    private static BlockMaterials.JavaTexture javaTexture(String name) {
        String path = "textures/block/" + name + ".png";
        var resource = PlatformClient.gameResource(Minecraft.getInstance(), Platform.id("minecraft", path));
        if (resource == null) return null;
        var animation =
            PlatformClient.gameResource(Minecraft.getInstance(), Platform.id("minecraft", path + ".mcmeta"));
        try (InputStream stream = resource.get()) {
            BufferedImage colour = ImageIO.read(stream);
            if (colour == null) return null;
            if (animation == null) return new BlockMaterials.JavaTexture(colour, null);
            try (InputStream meta = animation.get()) {
                return new BlockMaterials.JavaTexture(colour, meta.readAllBytes());
            }
        } catch (IOException unreadable) {
            return null;
        }
    }
}
