package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.fabric.impl.client.gametest.threading.ThreadingImpl;
import net.fabricmc.fabric.impl.client.gametest.util.ClientGameTestImpl;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.DatapackLoadFailureScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.server.packs.PackType;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reopen World from the pause menu's Add-Ons screen opens a world whose data packs then fail to load:
 * the world carries a data pack with a biome that does not decode. The world's own set is activated
 * once on the way, with no reload to the installed set between leaving and opening. Java's failure
 * screen shows, and its Back puts the installed set back and leaves the player on the world list.
 */
public final class ReopenRefusedClientGameTest implements FabricClientGameTest {
    private static final String TEST = "tp";
    private static final int PATIENCE = 1200;
    private static final List<AddonSet> ACTIVATED = new ArrayList<>();
    private static boolean recording;

    @Override
    public void runTest(ClientGameTestContext context) {
        Served.waitForInstalled(context);
        context.runOnClient(client -> ActiveAddons.onActivate(set -> {
            if (recording) ACTIVATED.add(set);
        }));
        TestWorldSave save;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            save = world.getWorldSave();
        }
        Served.waitForInstalled(context);
        Path root = save.getSaveDirectory();
        WorldAddonList.read(root).orElseThrow().naming(ActiveAddons.installed()).write(root);
        try {
            context.runOnClient(client -> PlatformClient.openWorld(root.getFileName().toString(), () -> { }));
            ClientGameTestImpl.waitForWorldLoad(context);
            breakDataPacks(root);

            context.runOnClient(client -> client.pauseGame(false));
            context.waitForScreen(PauseScreen.class);
            context.clickScreenButton("mcaddon.addons.button");
            context.waitForScreen(AddonsScreen.class);
            AddonRows.turn(context, TEST);
            context.runOnClient(client -> {
                ACTIVATED.clear();
                recording = true;
            });
            AddonRows.click(context, "Reopen World");
            context.waitForScreen(ConfirmScreen.class);
            AddonRows.click(context, "Reopen World");
            // The reload's overlay fades over the failure screen, and the game hands no click to a
            // screen while it is drawn.
            Worlds.waitForClient(context, client -> PlatformClient.currentScreen() instanceof DatapackLoadFailureScreen
                    && Worlds.overlay(client) == null,
                PATIENCE, () -> "A world whose data packs fail did not show Java's failure screen.");
            List<AddonSet> activated = context.computeOnClient(client -> List.copyOf(ACTIVATED));
            Assert.that(activated.size() == 1 && !ActiveAddons.isActive(TEST),
                "Reopen World activated " + activated.size() + " sets on the way to the world, not its own once.");

            AddonRows.click(context, CommonComponents.GUI_BACK.getString());
            Worlds.waitForClient(context, client -> PlatformClient.currentScreen() instanceof SelectWorldScreen
                    && Worlds.overlay(client) == null, PATIENCE,
                () -> "Back on the failure screen did not go to the world list: " + PlatformClient.currentScreen());
            Assert.that(ActiveAddons.isActive(TEST), "Back on the failure screen did not put the installed set back.");
        } finally {
            context.runOnClient(client -> recording = false);
            if (context.computeOnClient(client -> client.level != null)) {
                context.runOnClient(client -> PlatformClient.leaveWorld());
                context.waitFor(client -> !ThreadingImpl.isServerRunning && client.level == null, PATIENCE);
            }
            context.runOnClient(client -> PlatformClient.setScreen(null));
            Served.waitForInstalled(context);
        }
    }

    /** A data pack in the world whose one biome does not decode, which Java loads with the world's own. */
    private static void breakDataPacks(Path root) {
        Path pack = root.resolve("datapacks").resolve("broken");
        int format = SharedConstants.getCurrentVersion().packVersion(PackType.SERVER_DATA).major();
        try {
            Files.createDirectories(pack.resolve("data/broken/worldgen/biome"));
            Files.writeString(pack.resolve("pack.mcmeta"), "{\"pack\":{\"pack_format\":" + format
                + ",\"min_format\":" + format + ",\"max_format\":" + format + ",\"description\":\"broken\"}}");
            Files.writeString(pack.resolve("data/broken/worldgen/biome/bad.json"), "{}");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
