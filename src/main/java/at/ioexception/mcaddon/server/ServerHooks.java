package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.entity.Sensors;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.bedrock.behaviour.PlayerDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.SwingSounds;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.registry.AddonItems;
import at.ioexception.mcaddon.network.Channels;
import at.ioexception.mcaddon.script.CustomCommands;
import at.ioexception.mcaddon.script.ScriptBridge;
import at.ioexception.mcaddon.script.ScriptDebugger;
import at.ioexception.mcaddon.script.ScriptDiagnostics;
import at.ioexception.mcaddon.script.ScriptHost;
import at.ioexception.mcaddon.script.ScriptProfiler;
import at.ioexception.mcaddon.state.AddonState;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ties the add-ons to one running server.
 *
 * Everything with authority lives here: the state store, the script host, and the events that feed
 * it. A client in multiplayer never runs any of this; it is told what to draw.
 */
public final class ServerHooks {
    private static MinecraftServer running;

    private ServerHooks() {
    }

    public static MinecraftServer server() {
        return running;
    }

    public static AddonState state() {
        return running == null ? null : ServerSession.of(running).state();
    }

    public static ScriptHost scripts() {
        return running == null ? null : ServerSession.of(running).scripts();
    }

    public static void register() {
        at.ioexception.mcaddon.registry.RemovedAddons.register();
        at.ioexception.mcaddon.registry.PackSurfaces.register();
        ServerLifecycleEvents.SERVER_STARTED.register(ServerHooks::start);
        ServerLifecycleEvents.SERVER_STARTED.register(at.ioexception.mcaddon.registry.RecipeRules::collect);
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, reloaded) ->
            at.ioexception.mcaddon.registry.RecipeRules.collect(server));
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, reloaded) ->
            ServerSession.of(server).wearableSlots.forget());
        ServerLifecycleEvents.SERVER_STOPPING.register(ServerHooks::stop);
        ServerTickEvents.START_SERVER_TICK.register(server -> ScriptDiagnostics.beginTick());
        ServerTickEvents.END_SERVER_TICK.register(ServerHooks::tick);
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            boolean arrived = entity.tickCount == 0;
            AddonState state = ServerSession.of(level.getServer()).state();
            if (state != null) {
                EntityPropertySync.seed(entity, state);
                // Which component groups are on is state a pack changed rather than state it
                // declared, so it is read back before anything asks the entity what it carries.
                if (entity instanceof at.ioexception.mcaddon.entity.AddonEntity addon) {
                    addon.restoreGroups();
                }
                arrived = announce(entity, state);
            }
            at.ioexception.mcaddon.registry.AddonItems.keepDropped(entity);
            if (entity.tickCount == 0) at.ioexception.mcaddon.script.ScriptBridge.remember(entity);
            // Bedrock raises `entityLoad` for an entity read back from storage and `entitySpawn` for one
            // that comes into existence, never both for the same arrival.
            ScriptHost scripts = ServerSession.of(level.getServer()).scripts();
            if (arrived) {
                raiseEntityEvent(scripts, "entitySpawn", entity);
                WorldEvents.spawned(entity);
            } else {
                raiseEntityEvent(scripts, "entityLoad", entity);
            }
        });
        EntityTrackingEvents.START_TRACKING.register((entity, player) -> {
            AddonState state = ServerSession.of(player).state();
            if (state != null) EntityPropertySync.sendTo(player, entity, state);
            if (entity instanceof at.ioexception.mcaddon.entity.AddonEntity mount) mount.seats().sendTo(player);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            ScriptHost scripts = ServerSession.of(level.getServer()).scripts();
            if (scripts != null) scripts.bridge().pois.forgetChunk(level, chunk.getPos());
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof at.ioexception.mcaddon.entity.AddonEntity trader) trader.saveTrading();
            ServerSession session = ServerSession.of(level.getServer());
            entityRemoved(session.scripts(), entity);
            // A player is taken out of the world and put back in as a new object when it respawns.
            AddonState state = session.state();
            if (state != null && !(entity instanceof Player) && entity.getRemovalReason() != null
                && entity.getRemovalReason().shouldDestroy()) {
                state.left(entity.getUUID());
            }
        });
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.AFTER.register(
            (level, player, broken, was, blockEntity) -> {
                at.ioexception.mcaddon.entity.AddonEntity.noticeBlockBroken(level, broken, was);
                forgetBlockStore(level, broken, was);
            });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            at.ioexception.mcaddon.entity.AddonEntity.noticeHuntSucceeded(entity);
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("deadEntity", ScriptHost.EntityHandle.of(entity));
            fields.put("damageSource", DamageSources.describe(source));
            ScriptHost scripts = ServerSession.of(entity).scripts();
            if (scripts != null) scripts.raiseWorldEvent("entityDie", fields);
        });
        // Fabric gained an after-damage event in 1.21; before that a pack learns of damage only
        // through the death event.
        //? if >=1.21 {
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("hurtEntity", ScriptHost.EntityHandle.of(entity));
            fields.put("damage", (double) taken);
            fields.put("damageSource", DamageSources.describe(source));
            ScriptHost scripts = ServerSession.of(entity).scripts();
            if (scripts != null) scripts.raiseWorldEvent("entityHurt", fields);
        });
        //?}
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> running = null);
        CommandRegistrationCallback.EVENT.register(ServerHooks::registerCommands);
        Visitors.register();
        WorldEvents.register();
        Channels.receiveRequests((player, kind, body) -> {
            if (WorldPackSettings.KIND.equals(kind)) {
                WorldPackSettings.request(player, body);
            } else {
                ServerSession.of(player).webSockets.request(player, kind, body);
            }
        });
        // Both sides are asked whatever the other answers: a pack's script watches for the attempt
        // and not only for the damage that lands.
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            boolean lands = !(entity instanceof at.ioexception.mcaddon.entity.AddonEntity addon)
                || addon.sensors().letsDamageLand(source, amount);
            if (at.ioexception.mcaddon.registry.AddonItems.absorbed(entity, source, amount)) {
                return false;
            }
            return !hurtRefused(entity, source, amount) && lands;
        });
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.AFTER.register(
            (level, player, pos, broken, blockEntity) -> Sensors.blockBroken(level, player, pos, broken));
        Dialogues.register();
        // One channel and one screen serve both, so the id's sign is what says which is waiting.
        Channels.receiveFormResponse((player, formId, answer) -> {
            if (Dialogues.answers(formId)) {
                ServerSession.of(player).dialogues.respond(player, formId, answer);
            } else if (ServerSession.of(player).scripts() != null) {
                ServerSession.of(player).scripts().formResponse(player, formId, answer);
            }
        });
        Channels.receiveSwingMissed(player -> {
            SwingSounds swings = AddonItems.swingSoundsOf(player.getMainHandItem().getItem());
            if (swings != null) swings.play(player, SwingSounds.Moment.MISS);
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            startState(handler.player);
            ServerSession.of(server).music.joined(handler.player);
            ServerSession.of(server).rules.joined(handler.player);
            WorldPackSettings.tell(handler.player);
            ServerIdentity.joined(handler.player);
            at.ioexception.mcaddon.bedrock.entity.LevelSeed.joined(handler.player);
            playerJoined(handler.player);
        });
        // A connection is dropped on the thread reading it, and a script and the fog stacks belong
        // to the server thread, so the event is handed over rather than handled where the drop was
        // noticed.
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer left = handler.player;
            server.execute(() -> {
                ServerSession.of(server).left(left);
                playerLeft(left);
            });
        });
        // A respawn is the other way into the world, and the flag is how a pack tells the two apart.
        ServerPlayerEvents.AFTER_RESPAWN.register((from, to, alive) -> {
            PlayerDefinition player = PlayerDefinition.declared();
            if (player != null) player.applyTo(to);
            playerSpawned(to, false);
        });
    }

    /**
     * The food and experience a pack's own `entities/player.json` says a player starts with.
     *
     * Bedrock builds these into the player the moment it makes one, so they belong to a first join
     * and to a respawn rather than to every login: a second login has to read back what the last one
     * left. Nothing in Java writes down that a player has been here before, so the state store this
     * mod already keeps per player is what remembers it.
     */
    private static void startState(ServerPlayer player) {
        PlayerDefinition declared = PlayerDefinition.declared();
        AddonState state = ServerSession.of(player).state();
        if (declared == null || state == null) return;
        if (state.property(player.getUUID(), "player_start") != null) return;

        state.setProperty(player.getUUID(), "player_start", true);
        declared.applyTo(player);
    }

    /** A block a pack gave a store of its own takes that store with it when it is broken. */
    private static void forgetBlockStore(net.minecraft.world.level.Level level,
        net.minecraft.core.BlockPos position, net.minecraft.world.level.block.state.BlockState was) {
        AddonState state = ServerSession.of(level.getServer()).state();
        if (state == null) return;
        if (!(was.getBlock() instanceof at.ioexception.mcaddon.block.AddonBlock block)) return;
        if (!block.holdsState()) return;

        state.forgetBlock(at.ioexception.mcaddon.state.AddonState.blockKey(
            at.ioexception.mcaddon.platform.Platform.idOf(level.dimension()).toString(),
            position.getX(), position.getY(), position.getZ()));
    }

    /** A pack may refuse damage outright, which is what Bedrock's before event is for. */
    private static boolean hurtRefused(net.minecraft.world.entity.LivingEntity entity,
        net.minecraft.world.damagesource.DamageSource source, float amount) {
        ScriptHost scripts = ServerSession.of(entity).scripts();
        if (scripts == null) return false;

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("hurtEntity", ScriptHost.EntityHandle.of(entity));
        fields.put("damage", (double) amount);
        fields.put("damageSource", DamageSources.describe(source));
        return scripts.raiseCancellable("entityHurt", fields);
    }

    /**
     * Fabric raises the join inside `placeNewPlayer`, before the player list and the level hold the
     * player, so the script is handed the player through `remember` until they do.
     */
    private static void playerJoined(ServerPlayer player) {
        ScriptHost scripts = ServerSession.of(player).scripts();
        if (scripts == null) return;

        at.ioexception.mcaddon.script.ScriptBridge.remember(player);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("player", ScriptHost.EntityHandle.of(player));
        fields.put("playerId", player.getStringUUID());
        fields.put("playerName", player.getName().getString());
        scripts.raiseWorldEvent("playerJoin", fields);
        playerSpawned(player, true);
    }

    private static void playerSpawned(ServerPlayer player, boolean initial) {
        ScriptHost scripts = ServerSession.of(player).scripts();
        if (scripts == null) return;

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("player", ScriptHost.EntityHandle.of(player));
        fields.put("initialSpawn", initial);
        scripts.raiseWorldEvent("playerSpawn", fields);
    }

    /** The after event names a player who is already gone, so it carries names and not a handle. */
    private static void playerLeft(ServerPlayer player) {
        ScriptHost scripts = ServerSession.of(player).scripts();
        if (scripts == null) return;

        Map<String, Object> leaving = new LinkedHashMap<>();
        leaving.put("player", ScriptHost.EntityHandle.of(player));
        scripts.raiseCancellable("playerLeave", leaving);

        Map<String, Object> left = new LinkedHashMap<>();
        left.put("playerId", player.getStringUUID());
        left.put("playerName", player.getName().getString());
        scripts.raiseWorldEvent("playerLeave", left);
    }

    private static void start(MinecraftServer server) {
        running = server;
        ServerSession.of(server).start(server);
    }

    private static void stop(MinecraftServer server) {
        server.getAllLevels().forEach(level -> level.getAllEntities().forEach(entity -> {
            if (entity instanceof at.ioexception.mcaddon.entity.AddonEntity trader) trader.saveTrading();
        }));
        ScriptDebugger.closeCurrent();
        ScriptProfiler.stop();
        ScriptDiagnostics.stopCapture();
        ServerSession session = ServerSession.of(server);
        session.stopScripts();
        WorldPackSettings.forget();
        if (session.state() != null) {
            forgetLeft(server, session.state());
            session.state().save();
        }
    }

    /** Saving on a schedule as well as on shutdown, so a crash costs at most a minute of pack state. */
    private static void tick(MinecraftServer server) {
        ServerSession session = ServerSession.of(server);
        ScriptHost scripts = session.scripts();
        if (scripts != null) scripts.tick(server.getTickCount());
        session.worldEvents.endTick(server);
        session.unfoldings.tick();
        session.areaSchedules.tick(server);
        SelectorTags.finishAll();
        AddonState state = session.state();
        if (state != null) forgetLeft(server, state);
        if (state != null && server.getTickCount() % 1200 == 0) state.save();
        ScriptDiagnostics.endTick(server, scripts);
    }

    private static void forgetLeft(MinecraftServer server, AddonState state) {
        state.forgetLeft(entity -> java.util.stream.StreamSupport.stream(server.getAllLevels().spliterator(), false)
            .anyMatch(level -> level.getEntity(entity) != null));
    }

    /**
     * Held until the next tick rather than raised in place, the way Bedrock delivers it. A pack's
     * `spawnEntity` returns before its listeners hear about the entity, so a pack that spawns one and
     * then marks it as its own has done both by the time a listener asks whether it is marked.
     */
    private static boolean born(Entity entity) {
        return VanillaEvents.wasBred(entity)
            || entity instanceof at.ioexception.mcaddon.entity.AddonEntity addon && addon.born();
    }

    /**
     * Bedrock raises this once, as an entity comes into the world, and a pack's starting state is
     * usually set from it. A chunk loading the entity again does not raise it. A bred one is born
     * rather than spawned. The answer is whether this was the arrival.
     */
    public static boolean announce(Entity entity, AddonState state) {
        if (!state.firstAnnouncement(entity.getUUID())) return false;

        EntityEvents.trigger(entity, born(entity) ? "minecraft:entity_born" : "minecraft:entity_spawned", null, state);
        return true;
    }

    private static void raiseEntityEvent(ScriptHost scripts, String event, Entity entity) {
        if (scripts == null) return;

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("entity", ScriptHost.EntityHandle.of(entity));
        fields.put("cause", !event.equals("entitySpawn") ? "Loaded" : born(entity) ? "Born" : "Spawned");
        scripts.queueWorldEvent(event, fields);
    }

    /** The after event names an entity that no longer exists, so it carries its id and its type. */
    private static void entityRemoved(ScriptHost scripts, Entity entity) {
        if (scripts == null) return;

        Map<String, Object> leaving = new LinkedHashMap<>();
        leaving.put("removedEntity", ScriptHost.EntityHandle.of(entity));
        ScriptBridge.whileLeaving(entity, () -> scripts.raiseCancellable("entityRemove", leaving));

        Map<String, Object> removed = new LinkedHashMap<>();
        removed.put("removedEntityId", entity.getStringUUID());
        removed.put("typeId", AddonEntities.identifierOf(entity.getType()));
        scripts.raiseWorldEvent("entityRemove", removed);
    }

    /**
     * Java's tree gains `/bedrock`, which every Bedrock command is reached through, `/mcaddon`,
     * which reports what the packs asked for, and each command a pack's script declared.
     */
    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher,
        CommandBuildContext context, Commands.CommandSelection selection) {
        CustomCommands.rebuilt(dispatcher, BedrockTree.register(dispatcher, context));

        McAddonCommand.register(dispatcher);
    }

    /**
     * What `/mcaddon entities` prints: the gaps in what the packs' data asked for and what was
     * declined, for every add-on together, then for each add-on, then what no one add-on can be held to.
     */
    public static List<String> entitiesReport() {
        GapReport total = ActiveAddons.gaps();
        List<String> report = new java.util.ArrayList<>(total.gaps());
        if (report.isEmpty()) report.add("Everything the packs asked for is implemented.");
        report.addAll(total.answers());
        ActiveAddons.loaded().forEach(addon -> indented(report, addon.displayName() + ":", addon.gaps()));
        indented(report, "Not tied to one add-on:", GapReport.SHARED);
        return report;
    }

    private static void indented(List<String> report, String heading, GapReport gaps) {
        List<String> lines = gaps.lines();
        if (lines.isEmpty()) return;
        report.add(heading);
        lines.forEach(line -> report.add("    " + line));
    }

    /** What `/mcaddon scripts` prints, for the scripts running in this process. */
    public static List<String> scriptsReport(MinecraftServer server) {
        ScriptHost scripts = ServerSession.of(server).scripts();
        return scripts == null ? List.of("No pack scripts are running.") : scripts.coverage().report();
    }

    /**
     * `scriptevent` is how a behaviour pack's data half talks to its script half, fired from entity
     * events, animation timelines and functions. Without it, half of a pack's logic never runs.
     */
    static int scriptEvent(CommandSourceStack source, String id, String message) {
        ScriptHost scripts = ServerSession.of(source).scripts();
        if (scripts == null) return 0;

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", id);
        fields.put("message", message);
        fields.put("sourceType", source.getEntity() == null ? "Server" : "Entity");
        if (source.getEntity() != null) {
            fields.put("sourceEntity", ScriptHost.EntityHandle.of(source.getEntity()));
        }
        scripts.raiseSystemEvent("scriptEventReceive", fields);
        return 1;
    }
}
