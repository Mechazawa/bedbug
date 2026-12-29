package at.ioexception.mcaddon.platform;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Every call whose spelling differs between the supported Minecraft versions.
 *
 * Keeping them here is what lets the rest of the mod read as ordinary code. Whole-class renames are
 * handled by the string replacements in the buildscript instead.
 */
public final class Platform {
    private Platform() {
    }

    /** The factory replaced the public constructor in 1.21. */
    public static Identifier id(String namespace, String path) {
        //? if >=1.21 {
        return Identifier.fromNamespaceAndPath(namespace, path);
        //?} else {
        /*return new Identifier(namespace, path);
        *///?}
    }

    public static Identifier idOf(ResourceKey<?> key) {
        //? if >=26 {
        return key.identifier();
        //?} else {
        /*return key.location();
        *///?}
    }

    public static Entity entityByUuid(ServerLevel level, UUID uuid) {
        //? if >=26 {
        return level.getEntityInAnyDimension(uuid);
        //?} else {
        /*return level.getEntity(uuid);
        *///?}
    }

    public static Set<String> tagsOf(Entity entity) {
        //? if >=26 {
        return entity.entityTags();
        //?} else {
        /*return entity.getTags();
        *///?}
    }

    /** Ticks since dawn on day zero. The name changed when the clock moved to the overworld. */
    public static long dayTime(Level level) {
        //? if >=26 {
        return level.getOverworldClockTime();
        //?} else {
        /*return level.getDayTime();
        *///?}
    }

    //? if >=26 {
    /** The ticks a world clock has counted. 26.3 reads them off the clock's instance. */
    public static long clockTicks(net.minecraft.world.clock.ServerClockManager clocks,
        net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> clock) {
        //? if >=26.3 {
        /*return clocks.getInstance(clock).totalTicks();
        *///?} else {
        return clocks.getTotalTicks(clock);
        //?}
    }

    /** Whether a world clock stands still. Before 26.3 only the clock's saved state says so. */
    public static boolean clockPaused(net.minecraft.world.clock.ServerClockManager clocks,
        net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> clock) {
        //? if >=26.3 {
        /*return clocks.getInstance(clock).isPaused();
        *///?} else {
        net.minecraft.world.clock.ClockState state = clocks.packState().clocks().get(clock);
        return state != null && state.paused();
        //?}
    }
    //?}

    /**
     * The moon over a place, numbered from the full moon as both editions number it. From 26 the
     * phase is an environment attribute a data pack's timeline may move.
     */
    public static int moonPhase(Level level, net.minecraft.core.BlockPos pos) {
        //? if >=26 {
        return level.environmentAttributes()
            .getValue(net.minecraft.world.attribute.EnvironmentAttributes.MOON_PHASE, pos).index();
        //?} else {
        /*return (int) Math.floorMod(Math.floorDiv(level.getDayTime(), 24000L), 8L);
        *///?}
    }

    /** Whether the level's ticks run this tick, which `/tick freeze` stops. */
    public static boolean ticksRunNormally(Level level) {
        //? if >=1.21 {
        return level.tickRateManager().runsNormally();
        //?} else {
        /*return true;
        *///?}
    }

    /** One chunk's coordinates packed into the number Java keys its chunk maps by. */
    public static long chunkKey(int x, int z) {
        //? if >=26 {
        return net.minecraft.world.level.ChunkPos.pack(x, z);
        //?} else {
        /*return net.minecraft.world.level.ChunkPos.asLong(x, z);
        *///?}
    }

    /** The chunks a level holds forced, by their packed coordinates. */
    public static it.unimi.dsi.fastutil.longs.LongSet forcedChunks(ServerLevel level) {
        //? if >=26 {
        return level.getForceLoadedChunks();
        //?} else {
        /*return level.getForcedChunks();
        *///?}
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

    /** Holds a chunk for an add-on entity that ticks the world around it. */
    public static final ChunkHold HELD = new ChunkHold("mcaddon_held");

    /**
     * One reason a chunk stays loaded and ticking while this mod holds it, apart from every other.
     *
     * Each reason is a ticket type of its own, because the game keeps one ticket of a type on a
     * chunk, and letting go of a type shared with something else would let go of that too. For the
     * same reason the holds of one reason on a chunk are counted, and the ticket goes with the last
     * of them. None is
     * the ticket `/forceload` uses: that one is shared with the game, a game test and every data pack,
     * and is written into the saved world, so a server that stopped while a chunk was held would keep
     * it loaded for good. These are forgotten when the server stops.
     */
    public static final class ChunkHold {
        /** Chunks a ticket covers around the one it names, matching what a forced chunk gets. */
        private static final int RADIUS = 2;

        private final Map<ServerLevel, it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap> holds =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

        //? if >=26 {
        private final net.minecraft.server.level.TicketType type;
        //?} else {
        /*private final net.minecraft.server.level.TicketType<net.minecraft.world.level.ChunkPos> type;
        *///?}

        public ChunkHold(String name) {
            //? if >=26 {
            type = new net.minecraft.server.level.TicketType(net.minecraft.server.level.TicketType.NO_TIMEOUT,
                net.minecraft.server.level.TicketType.FLAG_LOADING
                    | net.minecraft.server.level.TicketType.FLAG_SIMULATION);
            //?} else {
            /*type = net.minecraft.server.level.TicketType.create(name,
                java.util.Comparator.comparingLong(net.minecraft.world.level.ChunkPos::toLong));
            *///?}
        }

        /** Keeps one chunk loaded and ticking until it is let go of again. */
        public void hold(ServerLevel level, net.minecraft.world.level.ChunkPos at) {
            if (counts(level).addTo(chunkKey(at.x(), at.z()), 1) > 0) return;
            //? if >=26 {
            level.getChunkSource().addTicketWithRadius(type, at, RADIUS);
            //?} else {
            /*level.getChunkSource().addRegionTicket(type, at, RADIUS, at);
            *///?}
        }

        /** Lets go of a held chunk, which loads and ticks on its own terms again. */
        public void release(ServerLevel level, net.minecraft.world.level.ChunkPos at) {
            it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap counts = counts(level);
            long key = chunkKey(at.x(), at.z());
            int before = counts.addTo(key, -1);
            if (before > 1) return;
            counts.remove(key);
            if (before < 1) return;
            //? if >=26 {
            level.getChunkSource().removeTicketWithRadius(type, at, RADIUS);
            //?} else {
            /*level.getChunkSource().removeRegionTicket(type, at, RADIUS, at);
            *///?}
        }

        private it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap counts(ServerLevel level) {
            return holds.computeIfAbsent(level, ignored -> new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap());
        }

        public boolean holds(ServerLevel level, net.minecraft.world.level.ChunkPos at) {
            //? if >=26 {
            return level.getDataStorage().computeIfAbsent(net.minecraft.world.level.TicketStorage.TYPE)
                .getTickets(at.pack()).stream().anyMatch(ticket -> ticket.getType() == type);
            //?} else {
            /*return level.getChunkSource().chunkMap.getDistanceManager().getTicketDebugString(at.toLong())
                .contains(type.toString());
            *///?}
        }
    }

    /**
     * Pushes a button through the block itself, so everything watching a button hears about it.
     *
     * Setting the powered state by hand would light the button and nothing else: the sound, the
     * neighbour update and the scheduled pop back out all live in here. 1.21 added the pusher.
     */
    public static void pressButton(net.minecraft.world.level.block.ButtonBlock button,
        net.minecraft.world.level.block.state.BlockState state, net.minecraft.world.level.Level level,
        net.minecraft.core.BlockPos at, net.minecraft.world.entity.player.Player pusher) {
        //? if >=1.21 {
        button.press(state, level, at, pusher);
        //?} else {
        /*button.press(state, level, at);
        *///?}
    }

    /** Flips a lever the same way, which 1.21 also gave a puller and a void return. */
    public static void pullLever(net.minecraft.world.level.block.LeverBlock lever,
        net.minecraft.world.level.block.state.BlockState state, net.minecraft.world.level.Level level,
        net.minecraft.core.BlockPos at, net.minecraft.world.entity.player.Player puller) {
        //? if >=1.21 {
        lever.pull(state, level, at, puller);
        //?} else {
        /*lever.pull(state, level, at);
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

    /**
     * Sets the weather outright and how long it lasts, in ticks.
     *
     * The level held the four numbers itself until 26 moved them into saved data of their own.
     */
    public static void setWeather(ServerLevel level, boolean raining, boolean thundering, int duration) {
        //? if >=26 {
        net.minecraft.world.level.saveddata.WeatherData weather = level.getWeatherData();
        weather.setRaining(raining);
        weather.setThundering(thundering);
        weather.setRainTime(raining ? duration : 0);
        weather.setThunderTime(thundering ? duration : 0);
        weather.setClearWeatherTime(raining ? 0 : duration);
        //?} else {
        /*level.setWeatherParameters(raining ? 0 : duration, duration, raining, thundering);
        *///?}
    }

    /** The buildable height range, lowest block and one past the highest. */
    public static int[] heightRange(ServerLevel level) {
        //? if >=26 {
        return new int[] {level.getMinY(), level.getMaxY() + 1};
        //?} else {
        /*return new int[] {level.getMinBuildHeight(), level.getMaxBuildHeight()};
        *///?}
    }

    /** Which chat type a message was sent as. The bound type became a holder in 1.20.5. */
    public static ResourceKey<net.minecraft.network.chat.ChatType> chatTypeOf(
        net.minecraft.network.chat.ChatType.Bound bound, net.minecraft.core.RegistryAccess access) {
        //? if >=1.21 {
        return bound.chatType().unwrapKey().orElse(null);
        //?} else {
        /*return access.registryOrThrow(net.minecraft.core.registries.Registries.CHAT_TYPE)
            .getResourceKey(bound.chatType()).orElse(null);
        *///?}
    }

    /** Names a stack the way an anvil does, which is what a name tag reads its name from. */
    public static void setCustomName(net.minecraft.world.item.ItemStack stack, String name) {
        //? if >=1.21 {
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
            net.minecraft.network.chat.Component.literal(name));
        //?} else {
        /*stack.setHoverName(net.minecraft.network.chat.Component.literal(name));
        *///?}
    }

    /** The stand-in player a game test acts through. 1.21 made it say which mode it is playing in. */
    public static net.minecraft.world.entity.player.Player mockPlayer(
        net.minecraft.gametest.framework.GameTestHelper helper) {
        //? if >=1.21 {
        return helper.makeMockPlayer(GameType.SURVIVAL);
        //?} else {
        /*return helper.makeMockPlayer();
        *///?}
    }

    /** A boss bar the server draws. 26 gave it the id every other bar already carried. */
    public static net.minecraft.server.level.ServerBossEvent bossBar(Component name) {
        //? if >=26 {
        return new net.minecraft.server.level.ServerBossEvent(UUID.randomUUID(), name,
            net.minecraft.world.BossEvent.BossBarColor.PURPLE,
            net.minecraft.world.BossEvent.BossBarOverlay.PROGRESS);
        //?} else {
        /*return new net.minecraft.server.level.ServerBossEvent(name,
            net.minecraft.world.BossEvent.BossBarColor.PURPLE,
            net.minecraft.world.BossEvent.BossBarOverlay.PROGRESS);
        *///?}
    }

    /**
     * Whether a block stops an entity moving through it.
     *
     * 26.3 answers this from the `blocks_motion` block tag; before it from the block being solid,
     * cobwebs and bamboo shoots aside.
     */
    public static boolean blocksMotion(net.minecraft.world.level.block.state.BlockState state) {
        //? if >=26.3 {
        /*return state.is(net.minecraft.tags.BlockTags.BLOCKS_MOTION);
        *///?} else {
        return state.blocksMotion();
        //?}
    }

    /** The blocks of a box, nearest first by Manhattan distance, out to the sum of the three sizes. */
    public static Iterable<net.minecraft.core.BlockPos> withinManhattan(net.minecraft.core.BlockPos centre,
        int x, int y, int z) {
        //? if >=26.3 {
        /*return net.minecraft.core.BlockPos.withinBoxByManhattanDistance(centre, x, y, z);
        *///?} else {
        return net.minecraft.core.BlockPos.withinManhattan(centre, x, y, z);
        //?}
    }

    /** Java's piston reactions, which 26.3 renamed after Bedrock's own. */
    //? if >=26.3 {
    /*public static final net.minecraft.world.level.material.PushReaction PUSH_PULL =
        net.minecraft.world.level.material.PushReaction.PUSH_PULL;
    public static final net.minecraft.world.level.material.PushReaction PUSH_ONLY =
        net.minecraft.world.level.material.PushReaction.PUSH;
    public static final net.minecraft.world.level.material.PushReaction POPPED =
        net.minecraft.world.level.material.PushReaction.POPPED;
    public static final net.minecraft.world.level.material.PushReaction IMMOVABLE =
        net.minecraft.world.level.material.PushReaction.IMMOVEABLE;
    public static final net.minecraft.world.level.material.PushReaction IGNORED =
        net.minecraft.world.level.material.PushReaction.IGNORE_ENTITY;
    *///?} else {
    public static final net.minecraft.world.level.material.PushReaction PUSH_PULL =
        net.minecraft.world.level.material.PushReaction.NORMAL;
    public static final net.minecraft.world.level.material.PushReaction PUSH_ONLY =
        net.minecraft.world.level.material.PushReaction.PUSH_ONLY;
    public static final net.minecraft.world.level.material.PushReaction POPPED =
        net.minecraft.world.level.material.PushReaction.DESTROY;
    public static final net.minecraft.world.level.material.PushReaction IMMOVABLE =
        net.minecraft.world.level.material.PushReaction.BLOCK;
    public static final net.minecraft.world.level.material.PushReaction IGNORED =
        net.minecraft.world.level.material.PushReaction.IGNORE;
    //?}
}
