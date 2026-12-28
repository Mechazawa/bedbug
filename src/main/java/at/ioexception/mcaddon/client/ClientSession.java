package at.ioexception.mcaddon.client;

import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.client.render.PlayerCamera;
import at.ioexception.mcaddon.client.render.PlayerFade;
import at.ioexception.mcaddon.client.render.PlayerFov;
import at.ioexception.mcaddon.client.render.PlayerHud;
import at.ioexception.mcaddon.client.render.PlayerRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

/**
 * What the server of one connection told this client about its own player.
 *
 * The play connection carries it, so it is made with the connection and gone with it: the next
 * connection starts with nothing the last one set. Each field is the one owner of its state. What
 * outlives a connection on purpose (the trusted server keys, the player's own pack settings, the
 * WebSocket a player opened) is not here.
 */
public final class ClientSession {
    /** What is answered while no connection is open. No instruction reaches it, so it holds the defaults. */
    private static final ClientSession NONE = new ClientSession();
    /** The session of the connection last seen open, until it is ended. */
    private static ClientSession followed;

    public final PlayerFov fov = new PlayerFov();
    public final PlayerControl control = new PlayerControl(fov);
    public final PlayerCamera camera = new PlayerCamera(control);
    public final PlayerFade fade = new PlayerFade();
    public final PlayerHud hud = new PlayerHud();
    public final PlayerInput input = new PlayerInput();
    public final PlayerRules rules = new PlayerRules();
    /** The fog `/fog` left on top of the player's stack, or null while it is empty. */
    private FogDefinition fog;

    /** The play connection class answers this through a mixin. */
    public interface Holder {
        ClientSession mcaddon$session();
    }

    public static ClientSession of(ClientPacketListener connection) {
        return ((Holder) connection).mcaddon$session();
    }

    /** The session of the open connection, or one holding only defaults while none is open. */
    public static ClientSession current() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection == null ? NONE : of(connection);
    }

    /** Null while the player's stack is empty, which leaves the game's own fog alone. */
    public FogDefinition fog() {
        return fog;
    }

    public void acceptFog(FogDefinition top) {
        fog = top;
    }

    /** Whether a connection carries this session, which is what an instruction may be handed to. */
    public boolean connected() {
        return this != NONE;
    }

    /**
     * Ends the session of a connection that is no longer the open one, which gives back what it changed
     * outside itself, such as the player's own camera.
     *
     * A connection the server closes is noticed on the network thread, and a task queued from there
     * can be dropped as the client takes the connection down. So this runs on the client's own thread
     * as a connection joins and on every client tick, which the client game tests do not run between
     * one connection and the next.
     */
    public static void follow(ClientSession open) {
        if (followed != null && followed != open) followed.camera.clear();
        followed = open.connected() ? open : null;
    }
}
