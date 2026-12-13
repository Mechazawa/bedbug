package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.block.NeighbourChanges;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * What one running server holds for the add-ons in memory.
 *
 * The server object carries it, so it is made with the server and gone with it: a world opened
 * after another starts with nothing the first one left, and a dedicated server sharing a process
 * with a client shares none of it. Each field is the one owner of its state. What is the same for
 * every server in the process (the registries, the installed and the active add-ons) is not here.
 */
public final class ServerSession {
    public final PlayerCameras cameras = new PlayerCameras();
    public final PlayerControlSchemes controlSchemes = new PlayerControlSchemes();
    public final PlayerAimAssists aimAssists = new PlayerAimAssists();
    public final PlayerFogs fogs = new PlayerFogs();
    public final PlayerHuds huds = new PlayerHuds();
    public final PlayerInputs inputs = new PlayerInputs();
    public final PropertyOverrides propertyOverrides = new PropertyOverrides();
    public final WorldEvents worldEvents = new WorldEvents();
    public final BlockEvents.Standings standings = new BlockEvents.Standings();
    public final NeighbourChanges neighbourChanges = new NeighbourChanges();
    public final WebSockets webSockets = new WebSockets();

    /** The server class answers this through a mixin. */
    public interface Holder {
        ServerSession mcaddon$session();
    }

    public static ServerSession of(MinecraftServer server) {
        return ((Holder) server).mcaddon$session();
    }

    public static ServerSession of(ServerPlayer player) {
        return of(player.level().getServer());
    }

    /** Drops what is held only while a player is connected. */
    void left(ServerPlayer player) {
        cameras.forget(player);
        controlSchemes.forget(player);
        aimAssists.forget(player);
        fogs.forget(player);
        huds.forget(player);
        inputs.forget(player);
        propertyOverrides.forget(player);
        worldEvents.forget(player);
        webSockets.forget(player);
    }
}
