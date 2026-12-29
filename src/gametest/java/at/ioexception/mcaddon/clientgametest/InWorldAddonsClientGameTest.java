package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.fabric.impl.client.gametest.context.TestSingleplayerContextImpl;
import net.fabricmc.fabric.impl.client.gametest.threading.ThreadingImpl;
import net.fabricmc.fabric.impl.client.gametest.util.ClientGameTestImpl;
import net.fabricmc.fabric.impl.client.gametest.world.TestWorldSaveImpl;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.Set;

/**
 * The pause menu's Add-Ons screen in a single player world switches the world's own list. The
 * Vibrant Visuals Tour, which a world made earlier names off, is turned On with the pointer: the list
 * is written at once, the world plays on without it and the screen says the switch applies when the
 * world opens again. The test add-on turned off warns that its content leaves the world, and turned
 * on again warns of nothing. Reopen World asks first, naming the tour as the one add-on it turns on,
 * and Cancel stays in the world. Confirmed, it saves, leaves and opens the world, which then plays the
 * tour and gives the player its guide book.
 */
public final class InWorldAddonsClientGameTest implements FabricClientGameTest {
    private static final String TOUR = "vvtour";
    private static final String TEST = "tp";
    private static final String HINT = "Changes apply the next time this world opens.";
    private static final String REOPEN = "Reopen World";
    private static final int PATIENCE = 1200;

    @Override
    public void runTest(ClientGameTestContext context) {
        Served.waitForInstalled(context);
        AddonSet before = ActiveAddons.installed();
        Path record = FabricLoader.getInstance().getConfigDir().resolve("mcaddon-bundled.json");
        Set<Path> earlier = BundledAddonsClientGameTest.entries(McAddonPaths.addons());
        Path shots = FabricLoader.getInstance().getGameDir().resolve("inworld-screenshots");
        try {
            TestWorldSave save;
            try (TestSingleplayerContext world = context.worldBuilder().create()) {
                save = world.getWorldSave();
            }
            Served.waitForInstalled(context);
            BundledAddonsClientGameTest.install(context);
            Path root = save.getSaveDirectory();
            WorldAddonList.read(root).orElseThrow().naming(ActiveAddons.installed()).write(root);

            context.runOnClient(client -> PlatformClient.openWorld(root.getFileName().toString(), () -> { }));
            ClientGameTestImpl.waitForWorldLoad(context);
            Assert.that(!ActiveAddons.isActive(TOUR), "A world naming the tour off plays it.");

            context.runOnClient(client -> client.pauseGame(false));
            context.waitForScreen(PauseScreen.class);
            context.clickScreenButton("mcaddon.addons.button");
            context.waitForScreen(AddonsScreen.class);
            Assert.that(shows(context, HINT), "The Add-Ons screen in a world does not say when a switch applies.");
            Assert.that("Off".equals(AddonRows.state(context, TOUR)), "The tour does not read Off in the world.");
            Assert.that(!reopenActive(context), "Reopen World can be pressed with nothing switched.");

            AddonRows.turn(context, TOUR);
            Assert.that("On".equals(AddonRows.state(context, TOUR)), "The switch did not turn the tour On.");
            Assert.that(WorldAddonList.read(root).orElseThrow().plays(AddonRows.uuid(TOUR)),
                "Turning the tour On did not write it into the world's list.");
            Assert.that(!ActiveAddons.isActive(TOUR), "Turning the tour On played it before the world opened again.");
            Assert.that(reopenActive(context), "Reopen World cannot be pressed with the tour switched On.");
            AddonRows.reveal(context, screen -> AddonRows.row(TOUR));
            BundledAddonsClientGameTest.screenshot(context, shots.resolve("pause-addons-tour-on.png"));

            AddonRows.turn(context, TEST);
            Assert.that(AddonRows.warning(context, TEST).contains("Bedbug deletes the blocks, mobs and items"),
                "The test add-on turned off does not warn that its content leaves the world: "
                    + AddonRows.warning(context, TEST));
            AddonRows.reveal(context, screen -> AddonRows.row(TEST));
            BundledAddonsClientGameTest.screenshot(context, shots.resolve("pause-addons-test-off.png"));
            AddonRows.turn(context, TEST);
            Assert.that(AddonRows.warning(context, TEST).isEmpty(), "The test add-on turned on again still warns.");

            AddonRows.click(context, REOPEN);
            context.waitForScreen(ConfirmScreen.class);
            BundledAddonsClientGameTest.screenshot(context, shots.resolve("reopen-confirm.png"));
            String asked = context.computeOnClient(client -> ((ConfirmScreen) PlatformClient.currentScreen())
                .getNarrationMessage().getString());
            String tour = AddonRows.installed(TOUR).displayName();
            Assert.that(asked.contains("Turns on: " + tour) && !asked.contains("Turns off"),
                "Reopen World does not ask first, naming the tour as the one change: " + asked);
            AddonRows.click(context, "Cancel");
            context.waitForScreen(AddonsScreen.class);
            Assert.that(context.computeOnClient(client -> client.level != null) && !ActiveAddons.isActive(TOUR),
                "Cancel on the question left the world or played the tour.");
            AddonRows.click(context, REOPEN);
            context.waitForScreen(ConfirmScreen.class);
            AddonRows.click(context, REOPEN);
            Worlds.waitForClient(context, client -> client.player != null && client.getSingleplayerServer() != null
                    && ActiveAddons.isActive(TOUR), PATIENCE,
                () -> "Reopen World did not open the world again playing the tour.");
            ClientGameTestImpl.waitForWorldLoad(context);
            Assert.that(ActiveAddons.isActive(TEST), "The test add-on is not active after the world opened again.");
            MinecraftServer server = context.computeOnClient(Minecraft::getSingleplayerServer);
            try (TestSingleplayerContext world = new TestSingleplayerContextImpl(context,
                new TestWorldSaveImpl(context, root), server)) {
                Worlds.waitForChunks(world);
                TourGuideClientGameTest.waitForGuide(context, world);
            }
            Served.waitForInstalled(context);
        } finally {
            if (context.computeOnClient(client -> client.level != null)) {
                context.runOnClient(client -> PlatformClient.leaveWorld());
                context.waitFor(client -> !ThreadingImpl.isServerRunning && client.level == null, PATIENCE);
            }
            BundledAddonsClientGameTest.restore(context, before, earlier, record);
        }
    }

    private static boolean shows(ClientGameTestContext context, String start) {
        return context.computeOnClient(client -> PlatformClient.currentScreen().children().stream()
            .filter(AbstractWidget.class::isInstance)
            .anyMatch(widget -> ((AbstractWidget) widget).getMessage().getString().startsWith(start)));
    }

    private static boolean reopenActive(ClientGameTestContext context) {
        return context.computeOnClient(client -> PlatformClient.currentScreen().children().stream()
            .filter(AbstractWidget.class::isInstance)
            .map(AbstractWidget.class::cast)
            .filter(widget -> widget.getMessage().getString().equals(REOPEN))
            .findFirst()
            .orElseThrow(() -> new AssertionError("The Add-Ons screen in a world has no " + REOPEN + " button."))
            .active);
    }
}
