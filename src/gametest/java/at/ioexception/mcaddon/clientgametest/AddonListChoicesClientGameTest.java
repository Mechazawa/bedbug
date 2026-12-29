package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.PlayerPackSettings;
import at.ioexception.mcaddon.client.screen.AddonReportScreen;
import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.client.screen.PackSettingsScreen;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.pack.PackSettings;
import at.ioexception.mcaddon.pack.PendingUpdates;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.report.Verdict;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.state.WorldAddonList;
import com.google.gson.JsonElement;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * The add-on lists with the two add-ons Bedbug carries installed.
 *
 * On the title screen the Showcase reads Off in new worlds and the test add-on On in new worlds. The
 * Showcase, which no world is playing, reads its compatibility verdict, which is not "off in this
 * world", and its own resource pack toggle changes with the pointer and is kept. Remove queues it for
 * the next start and Keep takes that back.
 *
 * A saved world with no list asks about the test add-on without warning about its dimension, which
 * the world never had, and Turn All On turns the test add-on on and leaves the Showcase and the Tour
 * off. Re-Create of a world whose list does not name the test add-on opens Create World without
 * asking and leaves the source world's list as it was.
 */
public final class AddonListChoicesClientGameTest implements FabricClientGameTest {
    private static final String SHOWCASE = "bb";
    private static final String TOUR = "vvtour";
    private static final String TEST = "tp";
    private static final String TWINKLES = "Moths leave a trail of motes: ";

    @Override
    public void runTest(ClientGameTestContext context) {
        Served.waitForInstalled(context);
        AddonSet before = ActiveAddons.installed();
        Path record = FabricLoader.getInstance().getConfigDir().resolve("mcaddon-bundled.json");
        Path chosen = FabricLoader.getInstance().getConfigDir().resolve("mcaddon-pack-settings.json");
        Set<Path> earlier = BundledAddonsClientGameTest.entries(McAddonPaths.addons());
        String chosenBefore = read(chosen);
        try {
            BundledAddonsClientGameTest.install(context);
            onTheTitleScreen(context, chosen);
            askedBeforeOpening(context);
        } finally {
            context.runOnClient(client -> PlatformClient.setScreen(null));
            write(chosen, chosenBefore);
            context.runOnClient(client -> {
                PackSettings.CHOSEN.replace(null);
                PlayerPackSettings.load();
            });
            BundledAddonsClientGameTest.restore(context, before, earlier, record);
        }
    }

    private static void onTheTitleScreen(ClientGameTestContext context, Path chosen) {
        context.runOnClient(client -> PlatformClient.setScreen(AddonsScreen.of(new TitleScreen())));
        context.waitForScreen(AddonsScreen.class);
        Assert.that(!ActiveAddons.isActive(SHOWCASE), "The Showcase is played with no world open.");
        Assert.that("Off in new worlds".equals(AddonRows.state(context, SHOWCASE))
                && "On in new worlds".equals(AddonRows.state(context, TEST)),
            "With no world open the rows do not say whether a new world plays each add-on: Showcase "
                + AddonRows.state(context, SHOWCASE) + ", test add-on " + AddonRows.state(context, TEST) + ".");

        AddonRows.clickOnRow(context, SHOWCASE, "Compatibility");
        context.waitForScreen(AddonReportScreen.class);
        Verdict.Level level = context.computeOnClient(client ->
            ((AddonReportScreen) PlatformClient.currentScreen()).report().verdict().level());
        Assert.that(level != Verdict.Level.OFF, "With no world open the Showcase reads off in this world.");
        AddonRows.click(context, "Done");
        context.waitForScreen(AddonsScreen.class);

        AddonRows.clickOnRow(context, SHOWCASE, "Settings");
        context.waitForScreen(PackSettingsScreen.class);
        Assert.that(AddonRows.shows(context, TWINKLES + "On"),
            "The Showcase's toggle does not read its declared default while the Showcase is off.");
        AddonRows.clickInColumn(context, TWINKLES + "On");
        Assert.that(AddonRows.shows(context, TWINKLES + "Off"), "Pressing the Showcase's toggle did not change it.");
        JsonElement kept = context.computeOnClient(client -> PackSettings.CHOSEN.toJson().get("bb:twinkles"));
        Assert.that(kept != null && !kept.getAsBoolean() && read(chosen).contains("bb:twinkles"),
            "The Showcase's toggle was not kept for when the Showcase plays.");
        AddonRows.click(context, "Done");
        context.waitForScreen(AddonsScreen.class);

        String entry = AddonRows.installed(SHOWCASE).pack().origin();
        AddonRows.clickRowBody(context, SHOWCASE);
        AddonRows.clickOnRow(context, SHOWCASE, "Remove");
        context.waitForScreen(ConfirmScreen.class);
        AddonRows.click(context, "Remove");
        context.waitForScreen(AddonsScreen.class);
        Assert.that(PendingUpdates.removing(McAddonPaths.cache(), entry), "Remove did not queue the Showcase.");
        AddonRows.clickOnRow(context, SHOWCASE, "Keep");
        Assert.that(!PendingUpdates.removing(McAddonPaths.cache(), entry), "Keep did not take the removal back.");
        Assert.that(context.computeOnClient(client -> PlatformClient.currentScreen().children().stream()
                .filter(AbstractWidget.class::isInstance)
                .anyMatch(widget -> ((AbstractWidget) widget).getMessage().getString().equals("Remove"))),
            "After Keep the Showcase's row does not offer Remove again.");
        AddonRows.click(context, "Done");
    }

    private static void askedBeforeOpening(ClientGameTestContext context) {
        Path root;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            root = world.getWorldSave().getSaveDirectory();
        }
        Served.waitForInstalled(context);
        String levelId = root.getFileName().toString();
        delete(root.resolve("data").resolve("mcaddon-addons.json"));

        context.runOnClient(client -> client.createWorldOpenFlows().openWorld(levelId, () -> { }));
        context.waitForScreen(AddonsScreen.class);
        Assert.that(AddonRows.warning(context, TEST).isEmpty(),
            "A world that never had the test add-on warns about its dimension: " + AddonRows.warning(context, TEST));
        AddonRows.clickInColumn(context, "Turn All On");
        Assert.that("On".equals(AddonRows.state(context, TEST)), "Turn All On left the test add-on off.");
        Assert.that("Off".equals(AddonRows.state(context, SHOWCASE)), "Turn All On turned the Showcase on.");
        Assert.that("Off".equals(AddonRows.state(context, TOUR)), "Turn All On turned the Tour on.");
        AddonRows.click(context, "Cancel");
        context.waitForScreen(SelectWorldScreen.class);

        WorldAddonList named = new WorldAddonList(List.of(
            new WorldAddonList.Entry(AddonRows.uuid(SHOWCASE), "Showcase", false)));
        named.write(root);
        context.runOnClient(client -> PlatformClient.setScreen(new SelectWorldScreen(null)));
        context.waitFor(client -> CreateWorldAddonsClientGameTest.entry(levelId) != null);
        context.runOnClient(client -> CreateWorldAddonsClientGameTest.entry(levelId).recreateWorld());
        Worlds.waitForClient(context, client -> Worlds.overlay(client) == null
                && (Worlds.screen(client) instanceof CreateWorldScreen
                    || Worlds.screen(client) instanceof AddonsScreen),
            Served.PATIENCE, () -> "Re-Create never opened Create World.");
        Assert.that(context.computeOnClient(client -> Worlds.screen(client) instanceof CreateWorldScreen),
            "Re-Create asked about the test add-on as if the source world were opening.");
        Assert.that(WorldAddonList.read(root).orElseThrow().equals(named),
            "Re-Create changed the source world's list: " + WorldAddonList.read(root));
        context.clickScreenButton("gui.cancel");
        Served.waitForInstalled(context);
    }

    private static String read(Path file) {
        try {
            return Files.isRegularFile(file) ? Files.readString(file) : null;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static void write(Path file, String content) {
        try {
            if (content == null) {
                Files.deleteIfExists(file);
            } else {
                Files.writeString(file, content);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static void delete(Path file) {
        try {
            Files.delete(file);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
