package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.server.ServerSession;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;

import java.util.List;

/**
 * The controls of a sound a script played, read back through the test pack's `sounds.js`.
 *
 * The chime's server definition gives it a second of game time, which the server counts and which
 * a pause holds and a seek moves. A client's half of each control is `SoundInstanceClientGameTest`'s.
 */
public final class SoundInstanceGameTests {
    private static final BlockPos STAND = new BlockPos(1, 2, 1);

    /** Each control refuses a value outside the bounds its binding declares, naming the argument. */
    @GameTest()
    public void eachSoundControlRefusesAValueOutsideItsBounds(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        BedrockLines.run(helper, PlatformCommands.commandSourceOf(listener.player(), helper.getLevel()),
            "scriptevent tp:sound_bounds");
        helper.runAfterDelay(5, () -> {
            listener.leave();
            String pitch = "ArgumentOutOfBoundsError_0.009999999776482582_10_0";
            List.of("pitch_low_" + pitch, "pitch_high_" + pitch,
                "volume_low_ArgumentOutOfBoundsError_0_10_0", "volume_high_ArgumentOutOfBoundsError_0_10_0",
                "seek_low_ArgumentOutOfBoundsError_0_1_0", "seek_past_ArgumentOutOfBoundsError_0_1_0",
                "fade_time_ArgumentOutOfBoundsError_0_Infinity_0",
                "fade_volume_ArgumentOutOfBoundsError_0_Infinity_1", "inside")
                .forEach(tag -> expectTag(helper, listener.player(), "tp:sound_bound_" + tag));
            helper.succeed();
        });
    }

    /** A paused chime's second stands still and cannot run out until the chime resumes. */
    @GameTest(maxTicks = 100)
    public void aPausedSoundHoldsItsPlaceAndCompletesOnlyAfterItResumes(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        CommandSourceStack source = PlatformCommands.commandSourceOf(listener.player(), helper.getLevel());
        BedrockLines.run(helper, source, "scriptevent tp:sound_pause");
        helper.runAfterDelay(30, () -> BedrockLines.run(helper, source, "scriptevent tp:sound_position"));
        helper.runAfterDelay(40, () -> {
            expectTag(helper, listener.player(), "tp:sound_position_0");
            expectNoTag(helper, listener.player(), "tp:sound_done_paused");
            BedrockLines.run(helper, source, "scriptevent tp:sound_resume");
        });
        helper.runAfterDelay(55, () -> expectNoTag(helper, listener.player(), "tp:sound_done_paused"));
        helper.runAfterDelay(80, () -> {
            listener.leave();
            expectTag(helper, listener.player(), "tp:sound_done_paused");
            helper.succeed();
        });
    }

    /** A chime sought to half way stands there at once and runs out half a second later. */
    @GameTest(maxTicks = 40)
    public void aSoughtSoundCountsOnFromTheSecondItWasMovedTo(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        CommandSourceStack source = PlatformCommands.commandSourceOf(listener.player(), helper.getLevel());
        BedrockLines.run(helper, source, "scriptevent tp:sound_seek");
        BedrockLines.run(helper, source, "scriptevent tp:sound_position");
        helper.runAfterDelay(18, () -> {
            listener.leave();
            expectTag(helper, listener.player(), "tp:sound_position_10");
            expectTag(helper, listener.player(), "tp:sound_done_sought");
            helper.succeed();
        });
    }

    private static void expectTag(GameTestHelper helper, Entity entity, String tag) {
        helper.assertTrue(Platform.tagsOf(entity).contains(tag),
            "The pack's script left " + Platform.tagsOf(entity) + " rather than " + tag + ".");
    }

    private static void expectNoTag(GameTestHelper helper, Entity entity, String tag) {
        helper.assertFalse(Platform.tagsOf(entity).contains(tag),
            "The pack's script left " + tag + " among " + Platform.tagsOf(entity) + ".");
    }
}
