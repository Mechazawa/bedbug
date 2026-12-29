package at.ioexception.mcaddon.platform;

import net.minecraft.resources.Identifier;

/** The client calls about screens, worlds and resources whose spelling differs between versions. */
public final class PlatformClient {
    private PlatformClient() {
    }

    /**
     * How far the player reaches an entity or a block. 1.20.1 holds both on the game mode, as the
     * game's own pick does: three blocks to an entity, or six in creative, and the pick range to a
     * block.
     */
    public static double interactionRange(net.minecraft.world.entity.player.Player player, boolean entity) {
        //? if >=1.21 {
        return entity ? player.entityInteractionRange() : player.blockInteractionRange();
        //?} else {
        /*net.minecraft.client.multiplayer.MultiPlayerGameMode mode =
            net.minecraft.client.Minecraft.getInstance().gameMode;
        return entity ? (mode.hasFarPickRange() ? 6 : 3) : mode.getPickRange();
        *///?}
    }

    /**
     * Opens a singleplayer world to the LAN on a port, without asking its guests to authenticate:
     * a development guest has no account, and 1.21.1 and 26 make the integrated server demand one.
     * The scope argument arrived in 26.2.
     */
    public static boolean publishServer(net.minecraft.client.server.IntegratedServer server, int port) {
        server.setUsesAuthentication(false);
        //? if >=26.3 {
        /*return server.publishServer(net.minecraft.server.MinecraftServer.MultiplayerScope.LAN, false, port);
        *///?} elif >=26.2 {
        return server.publishServer(net.minecraft.server.MinecraftServer.MultiplayerScope.LAN,
            net.minecraft.world.level.GameType.SURVIVAL, false, port);
        //?} else {
        /*return server.publishServer(net.minecraft.world.level.GameType.SURVIVAL, false, port);
        *///?}
    }

    /** Saves and leaves the world this client plays, as the pause menu's button does, until its server stops. */
    public static void leaveWorld() {
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
        //? if >=26 {
        client.disconnectFromWorld(net.minecraft.network.chat.Component.translatable("menu.savingLevel"));
        //?} elif >=1.21 {
        /*client.level.disconnect();
        client.disconnect(new net.minecraft.client.gui.screens.GenericMessageScreen(
            net.minecraft.network.chat.Component.translatable("menu.savingLevel")));
        *///?} else {
        /*client.level.disconnect();
        client.clearLevel(new net.minecraft.client.gui.screens.GenericDirtMessageScreen(
            net.minecraft.network.chat.Component.translatable("menu.savingLevel")));
        *///?}
    }

    /**
     * Opens a saved singleplayer world by its directory name, the way the world list does. Every
     * screen refusing the world (failed data packs, a backup question, an older version) runs
     * `onCancel` from its Back or Cancel and does nothing else, so `onCancel` sets the next screen.
     */
    public static void openWorld(String name, Runnable onCancel) {
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
        //? if >=1.21 {
        client.createWorldOpenFlows().openWorld(name, onCancel);
        //?} else {
        /*client.createWorldOpenFlows().loadLevel(client.screen, name);
        *///?}
    }

    /**
     * Queues a task for the client thread, even when called on it: `execute` runs a task called on
     * the client thread at once, inside whatever that thread is in the middle of. Renamed in 26.
     */
    public static void schedule(Runnable task) {
        //? if >=26 {
        net.minecraft.client.Minecraft.getInstance().schedule(task);
        //?} else {
        /*net.minecraft.client.Minecraft.getInstance().tell(task);
        *///?}
    }

    /** Opens a folder in the system's file manager. 26.3 moved this from `Util`'s platform to `Blaze3D`. */
    public static void openFolder(java.nio.file.Path folder) {
        //? if >=26.3 {
        /*com.mojang.blaze3d.Blaze3D.openPath(folder);
        *///?} else {
        net.minecraft.util.Util.getPlatform().openPath(folder);
        //?}
    }

    /** Opens a screen, or closes whatever is open when given null. Renamed in 26. */
    public static void setScreen(net.minecraft.client.gui.screens.Screen screen) {
        //? if >=26 {
        net.minecraft.client.Minecraft.getInstance().setScreenAndShow(screen);
        //?} else {
        /*net.minecraft.client.Minecraft.getInstance().setScreen(screen);
        *///?}
    }

    /** The screen open on this client, or null. 26.2 moved it onto the heads-up display. */
    public static net.minecraft.client.gui.screens.Screen currentScreen() {
        //? if >=26.2 {
        return net.minecraft.client.Minecraft.getInstance().gui.screen();
        //?} else {
        /*return net.minecraft.client.Minecraft.getInstance().screen;
        *///?}
    }

    /**
     * One of the game's own client resources, never a resource pack's, or null where the game has none.
     * From 26.3 the game's pack hands out its resources through `fullResources`.
     */
    public static net.minecraft.server.packs.resources.IoSupplier<java.io.InputStream> gameResource(
        net.minecraft.client.Minecraft client, Identifier id) {
        //? if >=26.3 {
        /*return client.getVanillaPackResources().fullResources()
            .getResource(net.minecraft.server.packs.PackType.CLIENT_RESOURCES, id);
        *///?} else {
        return client.getVanillaPackResources().getResource(net.minecraft.server.packs.PackType.CLIENT_RESOURCES, id);
        //?}
    }

    /** What the client lays over every screen while it loads, such as a resource reload, or null for nothing. */
    public static net.minecraft.client.gui.screens.Overlay overlay(net.minecraft.client.Minecraft client) {
        //? if >=26.2 {
        return client.gui.overlay();
        //?} else {
        /*return client.getOverlay();
        *///?}
    }

    /** The toasts the client is showing, which 26.2 moved onto its heads-up display. */
    public static net.minecraft.client.gui.components.toasts.ToastManager toasts(
        net.minecraft.client.Minecraft client) {
        //? if >=26.2 {
        return client.gui.toastManager();
        //?} else {
        /*return client.getToastManager();
        *///?}
    }
}
