package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.screen.AddonRow;
import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.impl.client.gametest.threading.ThreadingImpl;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * A saved world with no add-on list shows the player its list before it opens, every installed
 * add-on off, as Bedrock never adds a pack to an existing world by itself, with the rows above Bedrock
 * behaviour for vanilla. The player presses Turn All On with the pointer, which turns every add-on on
 * and leaves Bedrock behaviour for vanilla off, and presses Open World, and the world opens playing the test
 * add-on with the choice written. Opened again, the world asks nothing.
 *
 * Before that, Cancel and Escape each leave the list for the world list with nothing written, and the
 * world list carries an Add-Ons button beside its search box, clear of it also in a small window.
 */
public final class FirstOpenAddonsClientGameTest implements FabricClientGameTest {
    private static final String NAMESPACE = "tp";
    private static final String NOTE = "New add-ons are installed.";
    private static final String ALL_ON = "Turn All On";
    private static final int PATIENCE = 1200;

    private static boolean rowsAboveVanilla() {
        List<AbstractWidget> widgets = PlatformClient.currentScreen().children().stream()
            .filter(AbstractWidget.class::isInstance).map(AbstractWidget.class::cast).toList();
        int lastRow = widgets.stream().filter(AddonRow.class::isInstance).mapToInt(AbstractWidget::getY).max()
            .orElseThrow();
        int vanilla = widgets.stream().filter(widget -> widget.getMessage().getString()
            .startsWith("Bedrock behavior for vanilla")).mapToInt(AbstractWidget::getY).findFirst().orElseThrow();
        int allOn = allOnButton().getY();
        return allOn < lastRow && lastRow < vanilla;
    }

    private static void open(ClientGameTestContext context, Path root) {
        context.runOnClient(client -> client.createWorldOpenFlows()
            .openWorld(root.getFileName().toString(), () -> { }));
        context.waitForScreen(AddonsScreen.class);
        ScreenPictures.save(context, "first-open");
    }

    private static void backOnTheWorldList(ClientGameTestContext context, Path root, String left) {
        context.waitForScreen(SelectWorldScreen.class);
        Assert.that(context.computeOnClient(client -> client.level == null),
            left + " opened the world.");
        Assert.that(!Files.exists(root.resolve("data").resolve("mcaddon-addons.json")),
            left + " wrote the world's add-on list.");
    }

    /** The button is there once and clear of the search box, also after the window shrinks. */
    private static void theWorldListOpensTheAddOns(ClientGameTestContext context) {
        context.runOnClient(client -> PlatformClient.currentScreen().resize(320, 240));
        Assert.that(context.computeOnClient(client -> {
            List<AbstractWidget> widgets = PlatformClient.currentScreen().children().stream()
                .filter(AbstractWidget.class::isInstance).map(AbstractWidget.class::cast).toList();
            List<AbstractWidget> buttons = widgets.stream()
                .filter(widget -> widget.getMessage().getString().equals("Add-Ons...")).toList();
            AbstractWidget search = widgets.stream().filter(EditBox.class::isInstance).findFirst().orElseThrow();
            return buttons.size() == 1 && buttons.getFirst().getX() >= search.getX() + search.getWidth()
                && buttons.getFirst().getX() + buttons.getFirst().getWidth() <= 320;
        }), "The world list does not have one Add-Ons button beside its search box.");
        context.runOnClient(client -> PlatformClient.currentScreen()
            .resize(client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
        AddonRows.click(context, "Add-Ons...");
        context.waitForScreen(AddonsScreen.class);
        AddonRows.click(context, "Done");
        context.waitForScreen(SelectWorldScreen.class);
    }

    private static AbstractWidget allOnButton() {
        return PlatformClient.currentScreen().children().stream()
            .filter(AbstractWidget.class::isInstance).map(AbstractWidget.class::cast)
            .filter(widget -> widget.getMessage().getString().equals(ALL_ON))
            .findFirst().orElseThrow(() -> new AssertionError("The list has no " + ALL_ON + " button."));
    }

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
        open(context, root);
        AddonRows.click(context, "Cancel");
        backOnTheWorldList(context, root, "Cancel");
        theWorldListOpensTheAddOns(context);

        open(context, root);
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        backOnTheWorldList(context, root, "Escape");

        open(context, root);
        Assert.that(context.computeOnClient(client -> PlatformClient.currentScreen().children().stream()
                .filter(AbstractWidget.class::isInstance)
                .map(widget -> ((AbstractWidget) widget).getMessage().getString())
                .anyMatch(text -> text.startsWith(NOTE))),
            "A world with no add-on list opened its list without saying the add-ons are new to it.");
        Assert.that("Off".equals(AddonRows.state(context, NAMESPACE)),
            "An add-on new to a saved world reads On before the player chose it.");
        Assert.that(ActiveAddons.active() == before, "A set was activated before the player chose.");

        Assert.that(context.computeOnClient(client -> rowsAboveVanilla()),
            "The add-on rows do not come before Bedrock behaviour for vanilla.");
        AddonRows.clickInColumn(context, ALL_ON);
        Assert.that(context.computeOnClient(client -> PlatformClient.currentScreen().children().stream()
                .filter(AddonRow.class::isInstance).map(AddonRow.class::cast)
                .allMatch(row -> row.state().equals("On"))),
            "Turn All On left an add-on off.");
        Assert.that(!context.computeOnClient(client -> allOnButton().active),
            "Turn All On can still be pressed with every add-on on.");
        Assert.that(AddonRows.shows(context, "Bedrock behavior for vanilla: Off"),
            "Turn All On turned Bedrock behaviour for vanilla on.");
        AddonRows.click(context, "Open World");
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
