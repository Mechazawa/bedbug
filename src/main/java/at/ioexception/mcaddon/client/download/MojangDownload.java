package at.ioexception.mcaddon.client.download;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.download.DownloadProgress.Phase;
import at.ioexception.mcaddon.client.screen.DownloadProgressScreen;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.platform.Platform;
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

        /** The folder Bedrock's resource pack was fetched into, or null while it is not there to use. */
        @Override
        public Path held() {
            return ready() ? DefaultVisuals.resourcePack(listed.folder(McAddonPaths.cache())) : null;
        }
    },
    MATERIALS("blockMaterials") {
        private final BlockMaterials listed = BlockMaterials.listed();
        private volatile boolean reloadWanted;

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
            progress = DownloadProgress.of(Phase.CONVERTING);
            changed();
            boolean fresh = listed.converted(folder) == null;
            listed.convert(folder, MojangDownload::javaTexture, MojangDownload::javaParticle);
            reloadWanted = fresh;
        }

        @Override
        void use() {
        }

        @Override
        public Path held() {
            return option.get() ? listed.converted(listed.folder(McAddonPaths.cache())) : null;
        }

        /**
         * Reloads the resources once a new pack is converted and the title screen is up with nothing
         * loading, so the reload breaks into no screen the player uses and no world that is loading. In a
         * world the pack enters with the next reload the game makes.
         */
        @Override
        void tick(Minecraft client) {
            if (!reloadWanted || client.level != null || Platform.overlay(client) != null
                || !(Platform.currentScreen() instanceof TitleScreen)) {
                return;
            }
            apply(client);
        }

        @Override
        public void apply(Minecraft client) {
            if (!reloadWanted) return;
            reloadWanted = false;
            client.reloadResourcePacks();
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
    private Thread running;
    private volatile boolean stopped;
    private boolean agreeing;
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
        AddonPacks.lowestResources(MATERIALS::held);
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
        stopped = false;
        progress = DownloadProgress.of(Phase.CHECKING);
        running = new Thread(this::work, "Bedbug download " + optionName);
        running.setDaemon(true);
        running.start();
    }

    public boolean failed() {
        return progress.phase() == Phase.FAILED;
    }

    boolean ready() {
        return option.get() && progress.phase() == Phase.DONE;
    }

    private void chosen(boolean on) {
        if (!on) {
            stopped = true;
            progress = DownloadProgress.of(Phase.OFF);
            changed();
            return;
        }
        if (!agreeing) DownloadConsent.askFor(this);
    }

    private void work() {
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL).build()) {
            fetch(client);
            if (stopped) return;
            progress = DownloadProgress.of(Phase.DONE);
            changed();
            Minecraft.getInstance().execute(this::use);
        } catch (IOException | RuntimeException failure) {
            if (stopped) return;
            McAddon.LOGGER.warn("Could not download {}.", optionName, failure);
            Component reason = DownloadFailure.describe(failure);
            progress = DownloadProgress.failed(reason);
            changed();
            toast(Component.translatable("mcaddon.download.failed", reason), true);
        }
    }

    void started(long held) {
        progress = DownloadProgress.started(held, size(), System.nanoTime());
        changed();
        toast(state(), true);
    }

    void advanced(long held) {
        if (stopped) throw new java.io.UncheckedIOException(new IOException("stopped"));
        progress = progress.advanced(held, System.nanoTime());
        toast(state(), false);
    }

    void downloaded() {
        McAddon.LOGGER.info("Downloaded {} ({} MB) from Mojang's bedrock-samples.", optionName,
            DownloadProgress.megabytes(progress.held()));
        toast(Component.translatable("mcaddon.download.done"), true);
    }

    /** A request for one address, with a User-Agent naming Bedbug and nothing of the player. */
    InputStream open(HttpClient client, URI address) throws IOException {
        if (stopped) throw new IOException("stopped");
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
                    if (stopped) throw new IOException("stopped");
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
            if (Platform.currentScreen() instanceof DownloadProgressScreen) return;
            SystemToast.addOrUpdate(Platform.toasts(Minecraft.getInstance()), toast, title(), line);
        });
    }

    void changed() {
        Minecraft.getInstance().execute(() -> {
            use();
            DownloadConsent.refreshOptions();
        });
    }

    private static BufferedImage javaParticle(String name) {
        var resource = Platform.gameResource(Minecraft.getInstance(),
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
        var resource = Platform.gameResource(Minecraft.getInstance(), Platform.id("minecraft", path));
        if (resource == null) return null;
        var animation = Platform.gameResource(Minecraft.getInstance(), Platform.id("minecraft", path + ".mcmeta"));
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
