package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.fabric.impl.client.gametest.threading.ThreadingImpl;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A saved world with no add-on list shows the player its list before it opens, every installed
 * add-on off, as Bedrock never adds a pack to an existing world by itself. The player turns the test
 * add-on on with the pointer and presses Done, and the world opens playing it with the choice
 * written. Opened again, the world asks nothing.
 */
public final class FirstOpenAddonsClientGameTest implements FabricClientGameTest {
    private static final String NAMESPACE = "tp";
    private static final String NOTE = "This world has not used these add-ons before.";
    private static final int PATIENCE = 1200;

    @Override
    public void runTest(ClientGameTestContext context) {
        Served.waitForInstalled(context);
        TestWorldSave save;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            save = world.getWorldSave();
        }
        Served.waitForInstalled(context);
        Path root = save.getSaveDirectory();
        try {
            Files.delete(root.resolve("data").resolve("mcaddon-addons.json"));
        } catch (IOException undeleted) {
            throw new UncheckedIOException(undeleted);
        }

        AddonSet before = ActiveAddons.active();
        context.runOnClient(client -> client.createWorldOpenFlows()
            .openWorld(root.getFileName().toString(), () -> { }));
        context.waitForScreen(AddonsScreen.class);
        Assert.that(context.computeOnClient(client -> Platform.currentScreen().children().stream()
                .filter(AbstractWidget.class::isInstance)
                .map(widget -> ((AbstractWidget) widget).getMessage().getString())
                .anyMatch(text -> text.startsWith(NOTE))),
            "A world with no add-on list opened its list without saying the add-ons are new to it.");
        Assert.that("Off".equals(AddonRows.state(context, NAMESPACE)),
            "An add-on new to a saved world reads On before the player chose it.");
        Assert.that(ActiveAddons.active() == before, "A set was activated before the player chose.");

        AddonRows.turn(context, NAMESPACE);
        AddonRows.click(context, "Done");
        context.waitFor(client -> client.level != null && client.getSingleplayerServer() != null, PATIENCE);
        Worlds.waitForClient(context, client -> client.player != null, PATIENCE,
            () -> "The world did not open after the add-ons were chosen.");
        Assert.that(ActiveAddons.isActive(NAMESPACE), "The test add-on chosen on is not active in the world.");
        WorldAddonList written = WorldAddonList.read(root)
            .orElseThrow(() -> new AssertionError("The choice was not written into the world."));
        Assert.that(written.plays(AddonRows.uuid(NAMESPACE)), "The world's list does not have the test add-on on.");
        Assert.that(written.withNewcomers(ActiveAddons.installed()).isEmpty(),
            "The world's list leaves an installed add-on unnamed: " + written);

        context.runOnClient(client -> {
            client.level.disconnect(Component.translatable("menu.savingLevel"));
            client.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")), false);
        });
        // What Fabric's own close waits for before another world may open.
        context.waitFor(client -> !ThreadingImpl.isServerRunning && client.level == null, PATIENCE);
        context.waitTicks(2);
        Served.waitForInstalled(context);

        try (TestSingleplayerContext world = save.open()) {
            Worlds.waitForChunks(world);
            Assert.that(ActiveAddons.isActive(NAMESPACE), "The test add-on is not active when the world opens again.");
        }
        Served.waitForInstalled(context);
    }
}
