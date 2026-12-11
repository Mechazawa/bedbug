package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.resource.DefaultVisuals;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Bedrock's default visuals: Mojang's own water, sky, lighting, colour grading and fog files, which
 * lie under every add-on's while the graphics mode is Vibrant Visuals ({@link VibrantSettings}).
 *
 * With the option on, the client fetches whatever of them its cache lacks as it starts, on a thread
 * of its own, one request per file to Mojang's `bedrock-samples` on GitHub. Once every file is held
 * the settings are read again, so a world already open takes them at once. With the option off
 * nothing is fetched and the cached files are not used.
 */
public final class BedrockDefaults {
    public static final String KEY = "options.mcaddon.bedrockDefaults";
    public static final OptionInstance<Boolean> OPTION = OptionInstance.createBoolean(KEY,
        value -> Tooltip.create(describe()), true, BedrockDefaults::chosen);

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final DefaultVisuals LISTED = DefaultVisuals.listed();

    /** Where the download stands. */
    enum Phase { OFF, CHECKING, DOWNLOADING, DOWNLOADED, FAILED }

    private record Progress(Phase phase, int held, String reason) {
    }

    private static volatile Progress progress = new Progress(Phase.OFF, 0, null);
    private static Thread running;

    private BedrockDefaults() {
    }

    public static void register() {
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> start());
    }

    /** The folder Bedrock's resource pack was fetched into, or null while it is not there to use. */
    public static Path resourcePack() {
        Progress now = progress;
        return now.phase == Phase.DOWNLOADED && OPTION.get()
            ? DefaultVisuals.resourcePack(LISTED.folder(McAddonPaths.cache())) : null;
    }

    /** The option's tooltip: what it does, then where the download stands. */
    public static Component describe() {
        Progress now = progress;
        Component state = switch (now.phase) {
            case OFF -> Component.translatable(KEY + ".off");
            case CHECKING -> Component.translatable(KEY + ".checking");
            case DOWNLOADING -> Component.translatable(KEY + ".downloading", now.held, LISTED.files().size());
            case DOWNLOADED -> Component.translatable(KEY + ".downloaded");
            case FAILED -> Component.translatable(KEY + ".failed", now.reason);
        };
        return Component.translatable(KEY + ".tooltip").append("\n\n").append(state);
    }

    private static void chosen(boolean on) {
        if (on) {
            start();
            return;
        }
        progress = new Progress(Phase.OFF, 0, null);
        changed();
    }

    private static synchronized void start() {
        if (!OPTION.get()) {
            progress = new Progress(Phase.OFF, 0, null);
            return;
        }
        if (running != null && running.isAlive()) return;
        progress = new Progress(Phase.CHECKING, 0, null);
        running = new Thread(BedrockDefaults::fetch, "Bedbug default visuals");
        running.setDaemon(true);
        running.start();
    }

    private static void fetch() {
        Path folder = LISTED.folder(McAddonPaths.cache());
        List<DefaultVisuals.Listed> missing = LISTED.missing(folder);
        if (missing.isEmpty()) {
            McAddon.LOGGER.info("Using Bedrock's default visuals from {}.", McAddonPaths.shown(folder));
            finish(new Progress(Phase.DOWNLOADED, LISTED.files().size(), null));
            return;
        }

        progress = new Progress(Phase.DOWNLOADING, LISTED.files().size() - missing.size(), null);
        changed();
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL).build()) {
            LISTED.fetch(folder, address -> get(client, address),
                held -> progress = new Progress(Phase.DOWNLOADING, held, null));
            McAddon.LOGGER.info("Downloaded {} files of Bedrock's default visuals from Mojang's bedrock-samples ({}).",
                missing.size(), LISTED.commit().substring(0, 8));
            finish(new Progress(Phase.DOWNLOADED, LISTED.files().size(), null));
        } catch (IOException | RuntimeException failure) {
            String reason = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            McAddon.LOGGER.info("Could not download Bedrock's default visuals: {}", reason);
            finish(new Progress(Phase.FAILED, 0, reason));
        }
    }

    private static byte[] get(HttpClient client, URI address) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(address).timeout(TIMEOUT)
            .header("User-Agent", "Bedbug/" + McAddon.VERSION).GET().build();
        try {
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode() + " for " + address.getPath());
            }
            return response.body();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IOException("stopped", stopped);
        }
    }

    private static void finish(Progress done) {
        progress = done;
        changed();
    }

    /** Reads the settings again and shows the new state on an open options screen. */
    private static void changed() {
        Minecraft.getInstance().execute(() -> {
            VibrantSettings.refresh();
            VibrantOptions.refreshScreen();
        });
    }
}
