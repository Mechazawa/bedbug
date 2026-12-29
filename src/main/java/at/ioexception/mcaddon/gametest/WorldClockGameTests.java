package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.script.ScriptHost;
import at.ioexception.mcaddon.server.ServerSession;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;

/**
 * The world clocks a script reads and moves, through the test pack's `clock.js` probes: the clocks
 * the pack registers at startup, which this mod keeps and ticks, and Java's own overworld clock.
 * Before 26 there are no world clocks and each test succeeds without asserting.
 */
public final class WorldClockGameTests {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** A batch of its own, because the overworld's clock is the one every other test runs under. */
    private static final String WORLD_CLOCK = "mcaddon:gametest/world_clock";

    private static final BlockPos STAND = new BlockPos(1, 2, 1);

    /** Ticks for the events of a change to reach the script, which raises them once per tick. */
    private static final int DELIVERED = 3;

    private static boolean noClocks(GameTestHelper helper) {
        ScriptHost scripts = ServerSession.of(helper.getLevel().getServer()).scripts();
        if (scripts != null && scripts.bridge().clocks.available()) return false;
        helper.succeed();
        return true;
    }

    /**
     * A clock the pack registered runs a tick at a time, passes its repeating marker once every ten
     * ticks, and stands still while it is paused, with a pause and a resume heard once each.
     */
    @GameTest(structure = EMPTY, maxTicks = 80)
    public void aRegisteredClockTicksPassesItsMarkersAndStandsStillWhilePaused(GameTestHelper helper) {
        if (noClocks(helper)) return;

        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        CommandSourceStack source = PlatformCommands.commandSourceOf(listener.player(), helper.getLevel());
        long[] pausedAt = new long[1];
        BedrockLines.run(helper, source, "scriptevent tp:clock_tide start");
        helper.runAfterDelay(25, () -> {
            String[] read = take(helper, listener.player(), source, "tide", "read_");
            long time = Long.parseLong(read[0]);
            helper.assertTrue(time >= 20 && time <= 30, "The tide stood at " + time + " after 25 ticks.");
            long waves = time < 5 ? 0 : (time - 5) / 10 + 1;
            helper.assertTrue(Long.parseLong(read[1]) == waves,
                "The tide at " + time + " passed its marker " + read[1] + " times rather than " + waves + ".");
            BedrockLines.run(helper, source, "scriptevent tp:clock_tide pause");
        });
        helper.runAfterDelay(25 + DELIVERED, () -> {
            String[] read = take(helper, listener.player(), source, "tide", "read_");
            pausedAt[0] = Long.parseLong(read[0]);
            helper.assertTrue("true".equals(read[2]), "The tide did not say it was paused.");
        });
        helper.runAfterDelay(40, () -> {
            String[] read = take(helper, listener.player(), source, "tide", "read_");
            helper.assertTrue(Long.parseLong(read[0]) == pausedAt[0],
                "The paused tide moved from " + pausedAt[0] + " to " + read[0] + ".");
            expectTag(helper, listener.player(), "tp:tide_heard_1_0");
            BedrockLines.run(helper, source, "scriptevent tp:clock_tide resume");
        });
        helper.runAfterDelay(50, () -> {
            String[] read = take(helper, listener.player(), source, "tide", "read_");
            listener.leave();
            helper.assertTrue(Long.parseLong(read[0]) > pausedAt[0], "The resumed tide stood still.");
            expectTag(helper, listener.player(), "tp:tide_heard_1_1");
            helper.succeed();
        });
    }

    /**
     * A clock moves to its markers: `set` to the first time, `skipTo` to the next and back to the
     * first where there is no next, `rewindTo` to the last. Every call names its failure with the
     * error Bedrock names, the game's own markers cannot be removed, the registry refuses outside the
     * startup event, and a listener narrowed to one marker hears that marker alone.
     */
    @GameTest(structure = EMPTY, maxTicks = 40)
    public void aClockMovesToItsMarkersAndRefusesWhatBedrockRefuses(GameTestHelper helper) {
        if (noClocks(helper)) return;

        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        CommandSourceStack source = PlatformCommands.commandSourceOf(listener.player(), helper.getLevel());
        BedrockLines.run(helper, source, "scriptevent tp:clock_dial");
        helper.runAfterDelay(DELIVERED, () -> BedrockLines.run(helper, source, "scriptevent tp:clock_dial_heard"));
        helper.runAfterDelay(DELIVERED + 1, () -> {
            listener.leave();
            Entity player = listener.player();
            for (String tag : new String[] {
                "set_100", "skip_150", "rewind_30", "early_WorldClockRewindError", "again_30", "back_100",
                "missing_WorldClockTimeMarkerNotFoundError", "unset_WorldClockTimeMarkerNotFoundError",
                "bare_WorldClockAddTimeMarkerError", "same_WorldClockAddTimeMarkerError",
                "negative_WorldClockAddTimeMarkerError", "range_PropertyOutOfBoundsError", "late_7_3",
                "gone_WorldClockInvalidTimeMarkerError", "once_undefined", "unknown_WorldClockNotFoundError",
                "overworld_minecraft:overworld", "noon_6000", "keep_WorldClockRemoveMinecraftTimeMarkerError",
                "late_registry_WorldClockInvalidRegistryError", "refused_bare_WorldClockRegistrationError",
                "refused_twice_WorldClockRegistrationError", "refused_minecraft_WorldClockRegistrationError",
                "refused_marker_WorldClockRegistrationError",
                // Eight changes of time, the probe's start included, two of them landing on the
                // single marker.
                "heard_8_2",
            }) {
                expectTag(helper, player, "tp:dial_" + tag);
            }
            helper.succeed();
        });
    }

    /**
     * A clock at the top of its range asks the restart listeners before it moves on. Called off, it
     * stays at the top; given a new time, it starts again there, and the restart is a change of time.
     */
    @GameTest(structure = EMPTY, maxTicks = 40)
    public void aClockAtTheTopOfItsRangeRestartsWhereTheListenerSays(GameTestHelper helper) {
        if (noClocks(helper)) return;

        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        CommandSourceStack source = PlatformCommands.commandSourceOf(listener.player(), helper.getLevel());
        BedrockLines.run(helper, source, "scriptevent tp:clock_brink start");
        helper.runAfterDelay(15, () -> {
            String[] read = take(helper, listener.player(), source, "brink", "read_");
            listener.leave();
            String top = String.valueOf(Integer.MAX_VALUE);
            expectTag(helper, listener.player(), "tp:brink_restarts_" + top + "_" + top);
            long time = Long.parseLong(read[0]);
            helper.assertTrue(time >= 7 && time < 20, "The restarted clock stood at " + time + ".");
            // The start's own change of time, and the restart.
            helper.assertTrue("2".equals(read[1]), "The brink's time was heard changing " + read[1] + " times.");
            helper.succeed();
        });
    }

    /**
     * The overworld's clock is Java's own: a `/time set` is heard as a change landing on noon, and a
     * script pausing and resuming it pauses and resumes Java's clock.
     */
    @GameTest(structure = EMPTY, maxTicks = 40, environment = WORLD_CLOCK)
    public void theOverworldsClockIsJavasOwn(GameTestHelper helper) {
        if (noClocks(helper)) return;

        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        CommandSourceStack source = PlatformCommands.commandSourceOf(listener.player(), helper.getLevel());
        net.minecraft.server.MinecraftServer server = helper.getLevel().getServer();
        BedrockLines.run(helper, source, "scriptevent tp:clock_world start");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set 6000");
        BedrockLines.run(helper, source, "scriptevent tp:clock_world pause");
        //? if >=26 {
        net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> overworld = server.registryAccess()
            .lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK)
            .getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD);
        helper.assertTrue(Platform.clockPaused(server.clockManager(), overworld),
            "A script pausing the overworld's clock left Java's clock running.");
        //?}
        BedrockLines.run(helper, source, "scriptevent tp:clock_world resume");
        helper.runAfterDelay(DELIVERED, () -> {
            BedrockLines.run(helper, source, "scriptevent tp:clock_world read");
            listener.leave();
            Entity player = listener.player();
            expectTag(helper, player, "tp:world_heard_modified");
            expectTag(helper, player, "tp:world_heard_marker_minecraft:noon");
            expectTag(helper, player, "tp:world_heard_paused_minecraft:overworld");
            expectTag(helper, player, "tp:world_heard_resumed");
            //? if >=26 {
            expectTag(helper, player, "tp:world_time_" + Platform.clockTicks(server.clockManager(), overworld));
            //?}
            helper.succeed();
        });
    }

    /** The tag a probe left under `tp:<clock>_<prefix>`, taken off the player and split at `_`. */
    private static String[] take(GameTestHelper helper, Entity player, CommandSourceStack source, String clock,
        String prefix) {
        BedrockLines.run(helper, source, "scriptevent tp:clock_" + clock + " read");
        String start = "tp:" + clock + "_" + prefix;
        String tag = Platform.tagsOf(player).stream().filter(one -> one.startsWith(start)).findFirst().orElse(null);
        helper.assertTrue(tag != null, "The pack's script left " + Platform.tagsOf(player) + " and no " + start + ".");
        player.removeTag(tag);
        return tag.substring(start.length()).split("_");
    }

    private static void expectTag(GameTestHelper helper, Entity entity, String tag) {
        helper.assertTrue(Platform.tagsOf(entity).contains(tag),
            "The pack's script left " + Platform.tagsOf(entity) + " rather than " + tag + ".");
    }
}
