package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.download.DownloadConsent;
import at.ioexception.mcaddon.client.download.DownloadProgress;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.integration.IrisIntegration;
//? if <26.4 {
import at.ioexception.mcaddon.client.integration.SodiumIntegration;
//?}
import at.ioexception.mcaddon.client.render.GraphicsMode;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.client.screen.DownloadConsentScreen;
import at.ioexception.mcaddon.client.screen.DownloadProgressScreen;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.resource.BlockMaterials;
import at.ioexception.mcaddon.resource.DefaultVisuals;
import com.sun.net.httpserver.HttpServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
//? if <26.4 {
import net.caffeinemc.mods.sodium.client.config.ConfigManager;
//?}
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.resources.language.I18n;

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
import java.util.Optional;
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
 * end. Turn On Vibrant Visuals, offered while Graphics Mode is Classic, chooses it and puts the block
 * materials into the resources. With nothing staged the server answers
 * 404, which the screen and the option's tooltip name. With the source stopped, a download of the
 * visual files fails, and the screen names it and offers Retry. The consent, progress, done and failed
 * screens are saved as `screenshots/download-*.png` in the run directory.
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
        ShaderChoice before = ShaderChoice.current(context);
        try {
            before.clear(context);
            context.runOnClient(client -> GraphicsMode.OPTION.set(GraphicsMode.CLASSIC));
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

            context.runOnClient(client -> DownloadConsent.ask(PlatformClient.currentScreen()));
            context.waitForScreen(DownloadConsentScreen.class);
            context.takeScreenshot("download-consent");
            press(context, DownloadConsentScreen.DOWNLOAD);
            context.waitForScreen(DownloadProgressScreen.class);
            boolean seenProgress = false;
            boolean photographed = false;
            for (int tick = 0; tick < PATIENCE && !settled(); tick++) {
                List<String> lines = context.computeOnClient(client -> progressScreen().lines());
                seenProgress |= lines.stream().anyMatch(line -> line.contains(" MB/s, "));
                DownloadProgress visuals = MojangDownload.VISUALS.progress();
                if (visuals.bytesPerSecond() > 0 && visuals.percent() >= 30 && !photographed) {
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
                String finished = ": " + I18n.get("mcaddon.download.finished");
                Assert.that(lines.size() == 2 && lines.stream().allMatch(line -> line.endsWith(finished)),
                    () -> "The progress screen does not say both downloads are done: " + lines);
                Assert.that(listed.missing(folder).isEmpty(), "The default visuals are not all in the cache.");
                boolean iris = VibrantPack.irisLoaded();
                context.clickScreenButton(iris ? DownloadProgressScreen.VIBRANT : DownloadProgressScreen.DONE);
                Worlds.waitForClient(context,
                    client -> !(PlatformClient.currentScreen() instanceof DownloadProgressScreen)
                        && Worlds.overlay(client) == null
                        && client.getResourcePackRepository().getSelectedIds().contains(LOWEST), PATIENCE,
                    () -> "Turn On Vibrant Visuals did not put the block materials into the resources.");
                Assert.that(!iris || context.computeOnClient(client -> GraphicsMode.vibrant() && VibrantPack.chosen()),
                    "Turn On Vibrant Visuals did not leave Vibrant Visuals on with Bedbug Vibrant.");
                List<String> selected = context.computeOnClient(
                    client -> List.copyOf(client.getResourcePackRepository().getSelectedIds()));
                List<String> under = selected.subList(0, Math.max(0, selected.indexOf(LOWEST)));
                Assert.that(under.contains("vanilla")
                        && under.stream().allMatch(id -> id.equals("vanilla") || id.startsWith("fabric")),
                    () -> "The block materials are not under every add-on and resource pack: " + selected);
                failure(context, server, folder);
                restore(folder, served);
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
            before.restore(context);
        }
    }

    /**
     * What Iris drew with as the test began. The test starts from Iris drawing with no pack, so turning
     * Vibrant Visuals on asks nothing.
     */
    private record ShaderChoice(Optional<String> pack, boolean enabled) {
        static ShaderChoice current(ClientGameTestContext context) {
            if (!VibrantPack.irisLoaded()) return new ShaderChoice(Optional.empty(), false);
            return context.computeOnClient(
                client -> new ShaderChoice(IrisIntegration.chosenPack(), IrisIntegration.shadersEnabled()));
        }

        void clear(ClientGameTestContext context) {
            if (!VibrantPack.irisLoaded()) return;
            context.runOnClient(client -> IrisIntegration.choose(Optional.empty(), false));
        }

        /** Puts the mode the tests start in back, and then what Iris drew with. */
        void restore(ClientGameTestContext context) {
            context.runOnClient(client -> {
                GraphicsMode.OPTION.set(GraphicsMode.VIBRANT_VISUALS);
                if (VibrantPack.irisLoaded()) IrisIntegration.choose(pack, enabled);
            });
            try {
                Files.deleteIfExists(FabricLoader.getInstance().getConfigDir().resolve("mcaddon-shader-pack.txt"));
            } catch (IOException failed) {
                throw new UncheckedIOException(failed);
            }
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
     * With the source gone, a download of the visual files fails, and the progress screen names the
     * reason and offers Retry.
     */
    private static void failure(ClientGameTestContext context, HttpServer server, Path folder) {
        context.runOnClient(client -> {
            MojangDownload.VISUALS.decline();
            MojangDownload.MATERIALS.decline();
        });
        delete(folder);
        server.stop(0);
        context.runOnClient(client -> {
            MojangDownload.VISUALS.agree();
            PlatformClient.setScreen(new DownloadProgressScreen(new TitleScreen()));
        });
        Worlds.waitForClient(context, client -> MojangDownload.VISUALS.failed(), PATIENCE,
            () -> "The visual files did not fail with their source gone: " + MojangDownload.VISUALS.progress());
        context.waitTicks(2);
        //? if <26.4 {
        Assert.that(context.computeOnClient(client -> retryOffered()),
            "Sodium's Retry Downloads is greyed out after a failure.");
        //?}
        context.takeScreenshot("download-failed");
        List<String> lines = context.computeOnClient(client -> progressScreen().lines());
        Assert.that(lines.size() == 1 && !lines.get(0).endsWith(": " + I18n.get("mcaddon.download.finished")),
            () -> "The progress screen does not name the failure: " + lines);
        context.clickScreenButton(DownloadProgressScreen.NOT_NOW);
        context.runOnClient(client -> MojangDownload.VISUALS.decline());
        //? if <26.4 {
        Assert.that(!context.computeOnClient(client -> retryOffered()),
            "Sodium's Retry Downloads works with no failed download.");
        //?}
    }

    //? if <26.4 {
    private static boolean retryOffered() {
        // Sodium keeps the answer until a settings screen opens, which asks for it again.
        ConfigManager.CONFIG.invalidateGlobalRebuildDependents();
        return ConfigManager.CONFIG.getOption(SodiumIntegration.RETRY_DOWNLOADS).isEnabled();
    }
    //?}

    /** Puts the visual files the build staged back where the tests after this one read them. */
    private static void restore(Path folder, Map<String, byte[]> files) {
        files.forEach((path, bytes) -> {
            try {
                Files.createDirectories(folder.resolve(path).getParent());
                Files.write(folder.resolve(path), bytes);
            } catch (IOException failed) {
                throw new UncheckedIOException(failed);
            }
        });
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

    /** Presses the screen's button whose label is the key's text with its arguments, whatever they are. */
    private static void press(ClientGameTestContext context, String key) {
        String start = I18n.get(key, "").replace("( MB)", "").trim();
        context.runOnClient(client -> PlatformClient.currentScreen().children().stream()
            .filter(AbstractButton.class::isInstance)
            .map(AbstractButton.class::cast)
            .filter(button -> button.getMessage().getString().startsWith(start))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No button starts with " + start))
            .onPress(new MouseButtonInfo(0, 0)));
        context.waitTick();
    }

    private static DownloadProgressScreen progressScreen() {
        return (DownloadProgressScreen) PlatformClient.currentScreen();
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
