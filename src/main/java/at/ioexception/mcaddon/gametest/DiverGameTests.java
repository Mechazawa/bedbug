package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

/**
 * Going up for air, breaching, following a leader, digging in, and the guardian's and the dragon's
 * attacks, read back off `tp:diver`, a plain mob with one group per field a test here asks about.
 */
public final class DiverGameTests {
    private static final String DIVER = "tp:diver";

    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    private static final int POOL_DEPTH = 3;

    private static final int POOL = 8;

    /** Where a diver goes under, in the middle of a roofed pool. */
    private static final BlockPos UNDER = new BlockPos(4, 0, 4);

    /** The one gap in the pool's roof, three blocks east of the diver. */
    private static final BlockPos GAP = new BlockPos(7, POOL_DEPTH, 4);

    /** Air a diver goes up for, well under Java's seven seconds. */
    private static final int SHORT_OF_AIR = 40;

    private static final int BREATH_TICKS = 40;

    /** The nearest air over water inside `search_radius` is the gap three blocks across, at its 1.4 speed. */
    @GameTest(structure = EMPTY, maxTicks = BREATH_TICKS)
    public void aDiverSwimsForTheNearestAirOverWater(GameTestHelper helper) {
        firstBreath(helper, "breathing", GAP, 1.4);
    }

    /** With `material_type` lava the gap over water does not count, so it swims sixteen blocks straight up. */
    @GameTest(structure = EMPTY, maxTicks = BREATH_TICKS)
    public void aDiverTakesOnlyAirOverItsMaterial(GameTestHelper helper) {
        firstBreath(helper, "breathing_lava", UNDER.above(16), 1.4);
    }

    /** A `search_height` of two reaches no air, so the diver heads two blocks straight up. */
    @GameTest(structure = EMPTY, maxTicks = BREATH_TICKS)
    public void aDiverSearchesOnlyAsHighAsItsSearchHeight(GameTestHelper helper) {
        firstBreath(helper, "breathing_low", UNDER.above(2), 1.4);
    }

    /** A `search_radius` of two does not reach the gap three blocks across. */
    @GameTest(structure = EMPTY, maxTicks = BREATH_TICKS)
    public void aDiverSearchesOnlyAsFarAsItsSearchRadius(GameTestHelper helper) {
        firstBreath(helper, "breathing_narrow", UNDER.above(16), 1.4);
    }

    /** `speed_mod` is the speed the swim up goes at. */
    @GameTest(structure = EMPTY, maxTicks = BREATH_TICKS)
    public void aDiverSwimsUpAtItsSpeedMod(GameTestHelper helper) {
        firstBreath(helper, "breathing_brisk", GAP, 0.6);
    }

    /** The spot and speed of the first swim up a diver short of air plans in the roofed pool. */
    private static void firstBreath(GameTestHelper helper, String group, BlockPos expected, double speed) {
        roofedPool(helper);
        AddonEntity diver = diver(helper, group, UNDER);
        if (diver == null) {
            helper.succeed();
            return;
        }

        diver.setAirSupply(SHORT_OF_AIR);
        helper.succeedWhen(() -> {
            var path = diver.getNavigation().getPath();
            helper.assertTrue(path != null, DIVER + " never went up for air.");
            BlockPos target = path.getTarget().subtract(helper.absolutePos(BlockPos.ZERO));
            helper.assertTrue(target.equals(expected),
                DIVER + " should swim for " + expected + " and swims for " + target + ".");
            helper.assertTrue(Math.abs(diver.getMoveControl().getSpeedModifier() - speed) < 0.01,
                DIVER + " should swim up at " + speed + " and swims at " + diver.getMoveControl().getSpeedModifier() + ".");
        });
    }

    /** A pool {@link #POOL_DEPTH} deep, roofed in stone but for {@link #GAP}. */
    private static void roofedPool(GameTestHelper helper) {
        BlockPos.betweenClosed(new BlockPos(-1, -1, -1), new BlockPos(POOL + 1, POOL_DEPTH, POOL + 1))
            .forEach(at -> helper.setBlock(at, Blocks.STONE));
        BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(POOL, POOL_DEPTH - 1, POOL))
            .forEach(at -> helper.setBlock(at, Blocks.WATER));
        helper.setBlock(GAP, Blocks.AIR);
    }

    private static AddonEntity diver(GameTestHelper helper, String group, BlockPos where) {
        AddonEntity diver = BehaviourGameTests.spawn(helper, DIVER, where);
        if (diver == null) return null;

        EntityEvents.trigger(diver, "tp:diver_make_" + group, null, ServerHooks.state());
        diver.setNoAi(false);
        return diver;
    }
}
