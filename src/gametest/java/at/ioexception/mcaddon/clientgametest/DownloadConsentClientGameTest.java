package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.download.DownloadConsent;
import at.ioexception.mcaddon.client.download.DownloadConsentScreen;
import at.ioexception.mcaddon.client.download.DownloadProgress;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.resource.BlockMaterials;
import at.ioexception.mcaddon.resource.DefaultVisuals;
import com.sun.net.httpserver.HttpServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.TitleScreen;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Nothing of Mojang's is fetched before the player agrees, and an agreed download shows its progress.
 *
 * A server on 127.0.0.1 stands in for GitHub (`mcaddon.downloadSource`) and counts every request. It
 * serves the default visuals the build staged into the cache, moved out of the cache first, and no
 * block materials archive; the block materials the build staged are moved aside while it runs.
 * Answering Not now sends no request at all. Answering Download fetches the default visuals with
 * their progress counted in bytes, and the block materials fail with the server's answer, which the
 * option's tooltip then names.
 */
public final class DownloadConsentClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 600;

    @Override
    public void runTest(ClientGameTestContext context) {
        DefaultVisuals listed = DefaultVisuals.listed();
        Path folder = listed.folder(McAddonPaths.cache());
        Map<String, byte[]> served = held(listed, folder);
        delete(folder);
        Path staged = BlockMaterials.listed().folder(McAddonPaths.cache());
        Path aside = staged.resolveSibling(staged.getFileName() + ".aside");
        move(staged, aside);

        AtomicInteger requests = new AtomicInteger();
        HttpServer server = serve(listed, served, requests);
        System.setProperty("mcaddon.downloadSource", "http://127.0.0.1:" + server.getAddress().getPort());
        try {
            context.runOnClient(client -> {
                DownloadConsent.forget();
                DownloadConsent.ask(new TitleScreen());
            });
            context.waitForScreen(DownloadConsentScreen.class);
            context.clickScreenButton(DownloadConsentScreen.NOT_NOW);
            context.waitTicks(20);
            Assert.that(requests.get() == 0, () -> "Not now sent " + requests.get() + " requests.");
            Assert.that(context.computeOnClient(client -> !MojangDownload.VISUALS.option.get()
                    && !MojangDownload.MATERIALS.option.get() && DownloadConsent.asked()),
                "Not now left a download option on, or the question unrecorded.");

            context.runOnClient(client -> DownloadConsent.ask(Platform.currentScreen()));
            context.waitForScreen(DownloadConsentScreen.class);
            context.clickScreenButton(DownloadConsentScreen.DOWNLOAD);
            boolean seenProgress = false;
            for (int tick = 0; tick < PATIENCE && !settled(); tick++) {
                DownloadProgress now = MojangDownload.VISUALS.progress();
                seenProgress |= now.phase() == DownloadProgress.Phase.DOWNLOADING && now.total() == listed.size()
                    && now.percent() < 100;
                context.waitTick();
            }
            Assert.that(requests.get() > 0, "Download sent no request.");
            boolean complete = served.size() == listed.files().size();
            Assert.that(seenProgress || !complete, "The default visuals never showed their progress in bytes.");

            DownloadProgress visuals = MojangDownload.VISUALS.progress();
            if (complete) {
                Assert.that(visuals.phase() == DownloadProgress.Phase.DONE,
                    () -> "The default visuals ended " + visuals.phase() + ": " + visuals.reason());
                Assert.that(listed.missing(folder).isEmpty(), "The default visuals are not all in the cache.");
            } else {
                Assert.that(visuals.phase() == DownloadProgress.Phase.FAILED,
                    "The default visuals did not fail where the source lacks files.");
            }
            DownloadProgress materials = MojangDownload.MATERIALS.progress();
            Assert.that(materials.phase() == DownloadProgress.Phase.FAILED && materials.reason().contains("404"),
                () -> "The block materials ended " + materials.phase() + ": " + materials.reason());
            String tooltip = context.computeOnClient(client -> MojangDownload.MATERIALS.describe().getString());
            Assert.that(tooltip.contains("404"), () -> "The block materials' tooltip does not name the failure: "
                + tooltip);
        } finally {
            context.runOnClient(client -> {
                MojangDownload.VISUALS.decline();
                MojangDownload.MATERIALS.decline();
            });
            System.clearProperty("mcaddon.downloadSource");
            server.stop(0);
            move(aside, staged);
        }
    }

    /** Moves the block materials the build staged out of the way, and back. */
    private static void move(Path from, Path to) {
        if (!Files.exists(from)) return;
        try {
            delete(to);
            Files.move(from, to);
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    private static boolean settled() {
        return Stream.of(MojangDownload.values()).map(download -> download.progress().phase())
            .allMatch(phase -> phase == DownloadProgress.Phase.DONE || phase == DownloadProgress.Phase.FAILED);
    }

    /** The listed files the folder holds, by their path in the repository. */
    private static Map<String, byte[]> held(DefaultVisuals listed, Path folder) {
        Map<String, byte[]> held = new HashMap<>();
        listed.files().stream().filter(file -> Files.isRegularFile(folder.resolve(file.path())))
            .forEach(file -> {
                try {
                    held.put(file.path(), Files.readAllBytes(folder.resolve(file.path())));
                } catch (IOException unreadable) {
                    throw new UncheckedIOException(unreadable);
                }
            });
        return held;
    }

    private static HttpServer serve(DefaultVisuals listed, Map<String, byte[]> served, AtomicInteger requests) {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            String prefix = "/raw/" + listed.commit() + "/";
            server.createContext("/", exchange -> {
                requests.incrementAndGet();
                String path = exchange.getRequestURI().getPath();
                byte[] body = path.startsWith(prefix) ? served.get(path.substring(prefix.length())) : null;
                if (body == null) {
                    exchange.sendResponseHeaders(404, -1);
                    exchange.close();
                    return;
                }
                sleep();
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.start();
            return server;
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    /** Holds each file back a little, so the download lasts long enough to be watched. */
    private static void sleep() {
        try {
            Thread.sleep(40);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    private static void delete(Path folder) {
        if (!Files.exists(folder)) return;
        try (Stream<Path> walk = Files.walk(folder)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.delete(path);
                } catch (IOException failed) {
                    throw new UncheckedIOException(failed);
                }
            });
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }
}
