package at.ioexception.mcaddon.platform;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

import java.util.Set;
import java.util.UUID;

/**
 * The calls whose spelling differs between the supported Minecraft versions and that belong to no
 * theme of the other `Platform*` classes: ids, clocks, chunks and the few left over.
 *
 * Keeping them in this package is what lets the rest of the mod read as ordinary code. Whole-class
 * renames are handled by the string replacements in the buildscript instead.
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
