package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.download.DownloadProgress;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.render.VibrantOptions;
import at.ioexception.mcaddon.client.screen.AddonOptionsScreen;
import at.ioexception.mcaddon.client.screen.DownloadProgressScreen;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.resource.BlockMaterials;
import at.ioexception.mcaddon.resource.DefaultVisuals;
import com.sun.net.httpserver.HttpServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * What the download options do once the player has answered: the block materials leave the
 * resources when their option is turned off and come back when it is turned on again, Escape on a
 * finished download puts it to use as Done does, Cancel is saved to `options.txt`, a download turned
 * on again straight after Cancel runs while the cancelled request still waits on the network,
 * turning one download on while the other runs asks first, and an open options screen offers Retry
 * Downloads once a download fails.
 *
 * The block materials come from the cache the build staged. The visual files are moved out of the
 * cache and asked of a server on 127.0.0.1 that answers nothing until the test lets it, then 404.
 */
public final class DownloadOptionsClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 600;
    private static final String LOWEST = "mcaddon/bedrock_block_materials";

    @Override
    public void runTest(ClientGameTestContext context) {
        BlockMaterials materials = BlockMaterials.listed();
        if (!materials.missing(materials.folder(McAddonPaths.cache())).isEmpty()) {
            System.out.println("DownloadOptionsClientGameTest: no block materials are staged, so it asserts nothing.");
            return;
        }
        Path visuals = DefaultVisuals.listed().folder(McAddonPaths.cache());
        Path aside = visuals.resolveSibling(visuals.getFileName() + ".options-aside");
        move(visuals, aside);
        CountDownLatch answer = new CountDownLatch(1);
        AtomicInteger requests = new AtomicInteger();
        ExecutorService answering = Executors.newCachedThreadPool();
        HttpServer server = stalled(answer, requests, answering);
        System.setProperty("mcaddon.downloadSource", "http://127.0.0.1:" + server.getAddress().getPort());
        try {
            context.setScreen(TitleScreen::new);
            materialsFollowTheOption(context);
            escapeUsesWhatFinished(context);
            cancelAndAgainWhileWaiting(context, answer, requests);
        } finally {
            context.runOnClient(client -> {
                MojangDownload.VISUALS.decline();
                MojangDownload.MATERIALS.decline();
                client.options.save();
            });
            answer.countDown();
            System.clearProperty("mcaddon.downloadSource");
            server.stop(0);
            answering.shutdownNow();
            move(aside, visuals);
            context.setScreen(TitleScreen::new);
            Worlds.waitForClient(context, client -> !holdsMaterials(client) && Worlds.overlay(client) == null,
                PATIENCE, () -> "The block materials stayed in the resources after the test.");
        }
    }

    /** Turned off, the materials leave the resources; turned on again, they come back. */
    private static void materialsFollowTheOption(ClientGameTestContext context) {
        context.runOnClient(client -> MojangDownload.MATERIALS.agree());
        Worlds.waitForClient(context, DownloadOptionsClientGameTest::holdsMaterials, PATIENCE,
            () -> "The block materials never entered the resources: " + MojangDownload.MATERIALS.progress());
        context.runOnClient(client -> MojangDownload.MATERIALS.decline());
        Worlds.waitForClient(context, client -> !holdsMaterials(client) && Worlds.overlay(client) == null, PATIENCE,
            () -> "Turned off, the block materials stayed in the resources.");
        context.runOnClient(client -> MojangDownload.MATERIALS.agree());
        Worlds.waitForClient(context, DownloadOptionsClientGameTest::holdsMaterials, PATIENCE,
            () -> "Turned on again, the block materials did not come back into the resources.");
        context.runOnClient(client -> MojangDownload.MATERIALS.decline());
        Worlds.waitForClient(context, client -> !holdsMaterials(client) && Worlds.overlay(client) == null, PATIENCE,
            () -> "Turned off a second time, the block materials stayed in the resources.");
    }

    /**
     * Escape on the progress screen of a finished download puts it to use. Behind it stands a screen
     * other than the title screen, where nothing else would reload the resources.
     */
    private static void escapeUsesWhatFinished(ClientGameTestContext context) {
        context.runOnClient(client -> {
            MojangDownload.MATERIALS.agree();
            PlatformClient.setScreen(new DownloadProgressScreen(
                new ConfirmScreen(yes -> { }, Component.literal("behind"), Component.empty())));
        });
        Worlds.waitForClient(context, client -> MojangDownload.MATERIALS.progress().phase()
                == DownloadProgress.Phase.DONE, PATIENCE,
            () -> "The block materials never finished: " + MojangDownload.MATERIALS.progress());
        context.waitTicks(3);
        Assert.that(!context.computeOnClient(DownloadOptionsClientGameTest::holdsMaterials),
            "The block materials entered the resources before the player left the progress screen.");
        context.runOnClient(client -> Worlds.screen(client).onClose());
        Worlds.waitForClient(context, DownloadOptionsClientGameTest::holdsMaterials, PATIENCE,
            () -> "Escape on the finished download did not put the block materials to use.");
        context.runOnClient(client -> MojangDownload.MATERIALS.decline());
        context.setScreen(TitleScreen::new);
        Worlds.waitForClient(context, client -> !holdsMaterials(client) && Worlds.overlay(client) == null, PATIENCE,
            () -> "The block materials stayed in the resources after they were turned off.");
    }

    private static void cancelAndAgainWhileWaiting(ClientGameTestContext context, CountDownLatch answer,
        AtomicInteger requests) {
        context.runOnClient(client -> {
            MojangDownload.VISUALS.agree();
            client.options.save();
            PlatformClient.setScreen(new DownloadProgressScreen(new TitleScreen()));
        });
        Worlds.waitForClient(context, client -> requests.get() > 0, PATIENCE,
            () -> "The visual files were never asked for.");
        context.clickScreenButton(DownloadProgressScreen.CANCEL);
        Assert.that(saved(context).contains("mcaddon.bedrockDefaults:false"),
            "Cancel left options.txt with the visual files on.");

        context.runOnClient(client -> MojangDownload.VISUALS.agree());
        context.waitTicks(2);
        Assert.that(MojangDownload.VISUALS.running(),
            "Turned on again while the cancelled request waits, the visual files stand at "
                + MojangDownload.VISUALS.progress().phase() + ".");

        context.setScreen(TitleScreen::new);
        context.runOnClient(client -> MojangDownload.MATERIALS.option.set(true));
        context.waitTick();
        Assert.that(context.computeOnClient(client -> Worlds.screen(client) instanceof ConfirmScreen),
            "Turning the block materials on while the visual files download asked nothing.");
        context.clickScreenButton("mcaddon.download.notNow");
        Assert.that(!MojangDownload.MATERIALS.option.get(), "Not now left the block materials on.");

        context.setScreen(() -> new AddonOptionsScreen(new TitleScreen()));
        String retry = I18n.get(VibrantOptions.RETRY_DOWNLOADS);
        Assert.that(!labels(context).contains(retry), "The options offer Retry Downloads before anything failed.");
        answer.countDown();
        Worlds.waitForClient(context, client -> MojangDownload.VISUALS.failed(), PATIENCE,
            () -> "The visual files did not fail on the 404: " + MojangDownload.VISUALS.progress());
        context.waitTicks(3);
        Assert.that(labels(context).contains(retry),
            "The open options screen did not offer Retry Downloads once the download failed.");
    }

    private static boolean holdsMaterials(Minecraft client) {
        return client.getResourcePackRepository().getSelectedIds().contains(LOWEST);
    }

    private static List<String> labels(ClientGameTestContext context) {
        return context.computeOnClient(client -> widgets(Worlds.screen(client))
            .map(widget -> widget.getMessage().getString()).toList());
    }

    private static Stream<AbstractWidget> widgets(Object parent) {
        Stream<AbstractWidget> own = parent instanceof AbstractWidget widget ? Stream.of(widget) : Stream.empty();
        Stream<AbstractWidget> inner = parent instanceof ContainerEventHandler container
            ? container.children().stream().flatMap(DownloadOptionsClientGameTest::widgets) : Stream.empty();
        return Stream.concat(own, inner);
    }

    private static String saved(ClientGameTestContext context) {
        Path options = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("options.txt"));
        try {
            return Files.readString(options);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /** A source that holds every request until `answer` opens, then answers 404. */
    private static HttpServer stalled(CountDownLatch answer, AtomicInteger requests, ExecutorService answering) {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(answering);
            server.createContext("/", exchange -> {
                requests.incrementAndGet();
                try {
                    answer.await(2, TimeUnit.MINUTES);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    private static void move(Path from, Path to) {
        if (!Files.exists(from)) return;
        try {
            if (Files.exists(to)) throw new IllegalStateException(to + " is in the way.");
            Files.move(from, to);
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }
}
