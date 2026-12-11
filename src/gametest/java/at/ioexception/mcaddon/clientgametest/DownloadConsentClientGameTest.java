package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.download.DownloadConsent;
import at.ioexception.mcaddon.client.screen.DownloadConsentScreen;
import at.ioexception.mcaddon.client.screen.DownloadProgressScreen;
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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Nothing of Mojang's is fetched before the player agrees, and an agreed download shows its progress.
 *
 * A server on 127.0.0.1 stands in for GitHub (`mcaddon.downloadSource`) and counts every request. It
 * serves the default visuals the build staged into the cache, moved out of the cache first, and the
 * block materials the build staged, moved aside and served as one archive, each held back a little so
 * the download can be watched. Answering Not now sends no request at all. Answering Download opens the
 * progress screen, which counts megabytes while the downloads run and says Done for both once they
 * end, and Done puts the block materials into the resources. With nothing staged the server answers
 * 404, which the screen and the option's tooltip name. The consent, progress and done screens are
 * saved as `screenshots/download-*.png` in the run directory.
 */
public final class DownloadConsentClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 600;
    private static final int CHUNK = 65536;
    private static final String LOWEST = "mcaddon/bedrock_block_materials";

    @Override
    public void runTest(ClientGameTestContext context) {
        DefaultVisuals listed = DefaultVisuals.listed();
        Path folder = listed.folder(McAddonPaths.cache());
        Map<String, byte[]> served = held(listed, folder);
        delete(folder);
        Path staged = BlockMaterials.listed().folder(McAddonPaths.cache());
        Path aside = staged.resolveSibling(staged.getFileName() + ".aside");
        move(staged, aside);

        BlockMaterials materialsList = BlockMaterials.listed();
        byte[] archive = archive(materialsList, aside);
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = serve(listed, served, materialsList.commit(), archive, requests);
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
            context.takeScreenshot("download-consent");
            context.clickScreenButton(DownloadConsentScreen.DOWNLOAD);
            context.waitForScreen(DownloadProgressScreen.class);
            boolean seenProgress = false;
            boolean photographed = false;
            for (int tick = 0; tick < PATIENCE && !settled(); tick++) {
                List<String> lines = context.computeOnClient(client -> progressScreen().lines());
                boolean counting = lines.stream().anyMatch(line -> line.contains(" MB/s, "));
                seenProgress |= counting;
                if (counting && !photographed) {
                    context.takeScreenshot("download-progress");
                    photographed = true;
                }
                context.waitTick();
            }
            context.waitTicks(2);
            Assert.that(requests.get() > 0, "Download sent no request.");
            boolean complete = served.size() == listed.files().size() && archive != null;
            Assert.that(seenProgress || !complete, "The progress screen never showed a download's megabytes.");
            List<String> lines = context.computeOnClient(client -> progressScreen().lines());
            context.takeScreenshot("download-done");

            if (complete) {
                Assert.that(lines.size() == 2 && lines.stream().allMatch(line -> line.endsWith(": Done")),
                    () -> "The progress screen does not say both downloads are done: " + lines);
                Assert.that(listed.missing(folder).isEmpty(), "The default visuals are not all in the cache.");
                context.clickScreenButton(DownloadProgressScreen.DONE);
                Worlds.waitForClient(context, client -> !(Platform.currentScreen() instanceof DownloadProgressScreen)
                        && Worlds.overlay(client) == null
                        && client.getResourcePackRepository().getSelectedIds().contains(LOWEST), PATIENCE,
                    () -> "Done did not put the block materials into the resources.");
            } else {
                Assert.that(lines.stream().anyMatch(line -> line.contains("404")),
                    () -> "The progress screen does not name the failure: " + lines);
                String tooltip = context.computeOnClient(client -> MojangDownload.MATERIALS.describe().getString());
                Assert.that(tooltip.contains("404"), () -> "The block materials' tooltip does not name the failure: "
                    + tooltip);
                context.clickScreenButton(DownloadProgressScreen.NOT_NOW);
            }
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

    private static HttpServer serve(DefaultVisuals listed, Map<String, byte[]> served, String materialsCommit,
        byte[] archive, AtomicInteger requests) {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            String prefix = "/raw/" + listed.commit() + "/";
            server.createContext("/", exchange -> {
                requests.incrementAndGet();
                String path = exchange.getRequestURI().getPath();
                if (path.equals("/zip/" + materialsCommit) && archive != null) {
                    exchange.sendResponseHeaders(200, archive.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        for (int at = 0; at < archive.length; at += CHUNK) {
                            out.write(archive, at, Math.min(CHUNK, archive.length - at));
                            sleep();
                        }
                    }
                    return;
                }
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

    /**
     * The block materials the build staged, as the zip of the whole repository holds them, or null where
     * they are not all staged.
     */
    private static byte[] archive(BlockMaterials listed, Path staged) {
        if (!listed.missing(staged).isEmpty()) return null;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (var file : listed.files()) {
                zip.putNextEntry(new ZipEntry("bedrock-samples-" + listed.commit() + "/" + file.path()));
                zip.write(Files.readAllBytes(staged.resolve(file.path())));
                zip.closeEntry();
            }
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
        return bytes.toByteArray();
    }

    private static DownloadProgressScreen progressScreen() {
        return (DownloadProgressScreen) Platform.currentScreen();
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
