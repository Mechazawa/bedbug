package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.worldselection.EditWorldScreen;
import net.minecraft.world.level.storage.LevelStorageSource;

import java.nio.file.Path;
import java.util.List;

/**
 * Edit World's Add-Ons screen switches the add-ons in the world's own list and activates nothing.
 *
 * An installed add-on the list does not name reads Off, and warns of nothing, since the world holds
 * nothing of it. Each switch is written into the world's file at once. Every control is clicked with the pointer,
 * and Edit World with its Add-Ons button still fits the test window, 240 high at its scale. Bedrock
 * behaviour for vanilla reads Off for a world whose list does not turn it on, and its switch is
 * written into the same file. Opened again with the add-on on, the row the player turns off says
 * its blocks, mobs and items leave the world and, as the test add-on ships a dimension, that the
 * world may not open while a player is in it, and stops saying so once it is turned on again.
 */
public final class EditWorldAddonsClientGameTest implements FabricClientGameTest {
    private static final String NAMESPACE = "tp";
    private static final String SAVED_HINT = "Bedbug saves each change in the world immediately.";
    private static final String HINT = "Turn add-ons on or off for a world in Edit World.";
    private static final String VANILLA = "Bedrock behavior for vanilla: ";
    private static final String REMOVAL = "Bedbug deletes the blocks, mobs and items of this add-on";
    private static final String DIMENSION = "This add-on adds a dimension.";

    @Override
    public void runTest(ClientGameTestContext context) {
        Served.waitForInstalled(context);
        Path root;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            root = world.getWorldSave().getSaveDirectory();
        }
        Served.waitForInstalled(context);
        new WorldAddonList(List.of()).write(root);
        AddonSet active = ActiveAddons.active();

        openEditWorld(context, root);
        String outside = context.computeOnClient(client -> PlatformClient.currentScreen().children().stream()
            .filter(AbstractWidget.class::isInstance)
            .map(AbstractWidget.class::cast)
            .filter(widget -> widget.getY() < 0
                || widget.getY() + widget.getHeight() > PlatformClient.currentScreen().height)
            .map(widget -> widget.getMessage().getString())
            .toList()
            .toString());
        Assert.that("[]".equals(outside), "Edit World with its Add-Ons button puts " + outside + " off the screen.");
        AddonRows.click(context, "Add-Ons...");
        context.waitForScreen(AddonsScreen.class);
        ScreenPictures.save(context, "edit-world");
        Assert.that(!AddonRows.shows(context, HINT),
            "Edit World's Add-Ons screen says add-ons are switched elsewhere.");
        Assert.that(AddonRows.showsLineStarting(context, SAVED_HINT),
            "Edit World's Add-Ons screen does not say a switch is saved at once and Cancel does not undo it.");
        Assert.that("Off".equals(AddonRows.state(context, NAMESPACE)),
            "Edit World reads an installed add-on the world's list does not name as On.");
        Assert.that(AddonRows.warning(context, NAMESPACE).isEmpty(),
            "The row of an add-on the world never played warns: " + AddonRows.warning(context, NAMESPACE));

        AddonRows.turn(context, NAMESPACE);
        Assert.that("On".equals(AddonRows.state(context, NAMESPACE)), "The switch did not turn the test add-on On.");
        Assert.that(AddonRows.warning(context, NAMESPACE).isEmpty(), "The test add-on's row warns while it is on.");
        Assert.that(list(root).plays(AddonRows.uuid(NAMESPACE)), "Switching the test add-on on did not write it on.");

        AddonRows.turn(context, NAMESPACE);
        Assert.that("Off".equals(AddonRows.state(context, NAMESPACE)), "The switch did not turn the test add-on Off.");
        Assert.that(AddonRows.warning(context, NAMESPACE).isEmpty(),
            "The row of an add-on the world never played warns once it is turned off.");
        Assert.that(!list(root).plays(AddonRows.uuid(NAMESPACE)),
            "Switching the test add-on off did not write it off.");
        AddonRows.clickInColumn(context, VANILLA + "Off");
        Assert.that(list(root).bedrockForVanilla(), "Switching Bedrock behaviour for vanilla on did not write it on.");
        Assert.that(!list(root).plays(AddonRows.uuid(NAMESPACE)),
            "Switching Bedrock behaviour for vanilla turned the test add-on on.");
        AddonRows.clickInColumn(context, VANILLA + "On");
        Assert.that(!list(root).bedrockForVanilla(),
            "Switching Bedrock behaviour for vanilla off did not write it off.");
        Assert.that(ActiveAddons.active() == active, "Switching an add-on in Edit World activated a set.");
        Assert.that(!AddonRows.warning(context, NAMESPACE).contains(REMOVAL),
            "An add-on the world never played warns that its content leaves the world.");

        AddonRows.turn(context, NAMESPACE);
        AddonRows.click(context, "Done");
        context.waitForScreen(EditWorldScreen.class);
        AddonRows.click(context, "Add-Ons...");
        context.waitForScreen(AddonsScreen.class);
        Assert.that(!AddonRows.warning(context, NAMESPACE).contains(REMOVAL),
            "An add-on the world plays warns that its content leaves the world.");
        AddonRows.turn(context, NAMESPACE);
        Assert.that(AddonRows.warning(context, NAMESPACE).contains(REMOVAL),
            "An add-on the world played and Edit World turned off does not say its content leaves the world.");
        Assert.that(AddonRows.warning(context, NAMESPACE).contains(DIMENSION),
            "An add-on with a dimension the world played and Edit World turned off does not warn of it.");
        ScreenPictures.save(context, "edit-world-off");
        AddonRows.turn(context, NAMESPACE);
        Assert.that(AddonRows.warning(context, NAMESPACE).isEmpty(),
            "An add-on turned on again still warns: " + AddonRows.warning(context, NAMESPACE));

        AddonRows.click(context, "Done");
        context.waitForScreen(EditWorldScreen.class);
        AddonRows.click(context, "Cancel");
        context.waitFor(client -> !(PlatformClient.currentScreen() instanceof EditWorldScreen));
        Assert.that(ActiveAddons.active() == active, "Leaving Edit World activated a set.");
    }

    private static WorldAddonList list(Path root) {
        return WorldAddonList.read(root).orElseThrow(() -> new AssertionError("The world has no add-on list."));
    }

    private static void openEditWorld(ClientGameTestContext context, Path root) {
        context.runOnClient(client -> {
            try {
                LevelStorageSource.LevelStorageAccess access =
                    client.getLevelSource().validateAndCreateAccess(root.getFileName().toString());
                PlatformClient.setScreen(EditWorldScreen.create(client, access, changed -> {
                    access.safeClose();
                    PlatformClient.setScreen(null);
                }));
            } catch (Exception unopened) {
                throw new AssertionError("The test world could not be opened for editing.", unopened);
            }
        });
        context.waitForScreen(EditWorldScreen.class);
    }
}
