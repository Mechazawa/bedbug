package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.block.NeighbourChanges;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.script.CustomCommands;
import at.ioexception.mcaddon.script.ScriptHost;
import at.ioexception.mcaddon.state.AddonState;
import at.ioexception.mcaddon.structure.StructurePlacement;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

import java.util.Map;

/**
 * What one running server holds for the add-ons in memory.
 *
 * The server object carries it, so it is made with the server and gone with it: a world opened
 * after another starts with nothing the first one left, and a dedicated server sharing a process
 * with a client shares none of it. Each field is the one owner of its state. What is the same for
 * every server in the process (the registries, the installed and the active add-ons) is not here.
 */
public final class ServerSession {
    private AddonState state;
    private ScriptHost scripts;
    private ServerIdentity identity;
    public final PlayerCameras cameras = new PlayerCameras();
    public final PlayerControlSchemes controlSchemes = new PlayerControlSchemes();
    public final PlayerAimAssists aimAssists = new PlayerAimAssists();
    public final PlayerFogs fogs = new PlayerFogs();
    public final PlayerHuds huds = new PlayerHuds();
    public final PlayerInputs inputs = new PlayerInputs();
    public final PropertyOverrides propertyOverrides = new PropertyOverrides();
    public final BedrockRules rules = new BedrockRules();
    public final MobEvents mobEvents = new MobEvents();
    public final Visitors visitors = new Visitors();
    public final TickingAreas tickingAreas = new TickingAreas();
    public final AreaSchedules areaSchedules = new AreaSchedules();
    public final Music music = new Music();
    public final Dialogues dialogues = new Dialogues();
    public final StructurePlacement.Unfoldings unfoldings = new StructurePlacement.Unfoldings();
    public final WorldEvents worldEvents = new WorldEvents();
    public final BlockEvents.Standings standings = new BlockEvents.Standings();
    public final NeighbourChanges neighbourChanges = new NeighbourChanges();
    public final WebSockets webSockets = new WebSockets();
    public final WearableSlots wearableSlots = new WearableSlots();
    public final Cheats cheats = new Cheats();

    /** The add-on state saved with the world, from the moment the server has started until it stops. */
    public AddonState state() {
        return state;
    }

    /** The add-ons' scripts, while the server runs and an active add-on ships one. */
    public ScriptHost scripts() {
        return scripts;
    }

    /** The key the server identifies itself with, from the moment it has started. */
    public ServerIdentity identity() {
        return identity;
    }

    /** The server class answers this through a mixin. */
    public interface Holder {
        ServerSession mcaddon$session();
    }

    public static ServerSession of(MinecraftServer server) {
        return ((Holder) server).mcaddon$session();
    }

    public static ServerSession of(CommandSourceStack source) {
        return of(source.getServer());
    }

    public static ServerSession of(ServerPlayer player) {
        return of(player.level().getServer());
    }

    /** The session of the server a level belongs to, or null for a level a client holds. */
    public static ServerSession of(Level level) {
        MinecraftServer server = level.getServer();
        return server == null ? null : of(server);
    }

    /** The session of the server an entity is in, or null for an entity a client holds. */
    public static ServerSession of(Entity entity) {
        return of(entity.level());
    }

    /** The add-on state of the server an entity is in, or null for an entity a client holds. */
    public static AddonState stateOf(Entity entity) {
        ServerSession session = of(entity);
        return session == null ? null : session.state;
    }

    /** The scripts of the server a level belongs to, or null for a level a client holds. */
    public static ScriptHost scriptsOf(Level level) {
        ServerSession session = of(level);
        return session == null ? null : session.scripts;
    }

    void start(MinecraftServer server) {
        state = AddonState.load(server.getWorldPath(LevelResource.ROOT).resolve("data/mcaddon-state.json"));
        state.forgetPropertiesMadeOf(at.ioexception.mcaddon.entity.AddonEntity::republishes);
        tickingAreas.load(state, server);
        areaSchedules.load(state);
        mobEvents.load(state, server);
        rules.load(state);
        WorldPackSettings.load(state);
        cheats.start(server);
        identity = ServerIdentity.load();
        visitors.load(state);
        scripts = ScriptHost.start(server, ActiveAddons.active().packs().packs(), state);
        if (scripts != null) {
            CustomCommands.install(server, scripts);
            scripts.raiseWorldEvent("worldLoad", Map.of());
        }
    }

    void stopScripts() {
        if (scripts == null) return;

        scripts.raiseSystemBeforeEvent("shutdown", Map.of());
        // A test area started and never cleared is holding its chunks, and a chunk held by a
        // server that is going away is held by nobody.
        scripts.bridge().gametests.clearAll();
        scripts.stop();
        scripts = null;
        CustomCommands.forget();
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
        dialogues.forget(player);
        worldEvents.forget(player);
        webSockets.forget(player);
    }
}
