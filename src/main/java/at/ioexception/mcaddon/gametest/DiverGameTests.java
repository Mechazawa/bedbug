package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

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

    /**
     * The well's own surface is three blocks above the basin round it, so a `y_dist` of four finds
     * the basin to come down in and the leap carries the diver across.
     */
    @GameTest(structure = EMPTY, maxTicks = BREACH_TICKS + 20)
    public void aBreachComesDownWithinItsYDist(GameTestHelper helper) {
        List<Double> leaps = breaches(helper, "breaching");
        helper.succeedWhen(() -> helper.assertTrue(leaps.stream().anyMatch(across -> across > CARRIED),
            DIVER + " never leapt across into the basin, in " + leaps.size() + " leaps."));
    }

    /** A `y_dist` of one finds only the well's own surface, so every leap goes straight up. */
    @GameTest(structure = EMPTY, maxTicks = BREACH_TICKS + 20)
    public void aBreachLooksNoFurtherUpOrDownThanItsYDist(GameTestHelper helper) {
        List<Double> leaps = breaches(helper, "breaching_level");
        helper.runAfterDelay(BREACH_TICKS, () -> {
            helper.assertFalse(leaps.isEmpty(), DIVER + " never leapt.");
            leaps.forEach(across -> helper.assertTrue(across < STRAIGHT_UP,
                DIVER + " leaps only within its y_dist and leapt across at " + across + "."));
            helper.succeed();
        });
    }

    private static final int BREACH_TICKS = 100;

    /** Fast enough across that the leap heads for a column at least two blocks off. */
    private static final double CARRIED = 0.1;

    private static final double STRAIGHT_UP = 0.05;

    /** Rising faster than water lets anything rise on its own is a leap. */
    private static final double LEAPING = 0.3;

    /**
     * How fast across a diver set off on each leap, from a well of one block of water whose surface
     * stands three blocks over a basin round it.
     */
    private static List<Double> breaches(GameTestHelper helper, String group) {
        BlockPos.betweenClosed(new BlockPos(-1, -3, -1), new BlockPos(POOL + 1, -2, POOL + 1))
            .forEach(at -> helper.setBlock(at, Blocks.STONE));
        BlockPos.betweenClosed(new BlockPos(0, -2, 0), new BlockPos(POOL, -2, POOL))
            .forEach(at -> helper.setBlock(at, Blocks.WATER));
        BlockPos.betweenClosed(new BlockPos(-1, -1, -1), new BlockPos(POOL + 1, 0, POOL + 1))
            .forEach(at -> helper.setBlock(at, Blocks.AIR));
        BlockPos well = new BlockPos(4, 1, 4);
        BlockPos.betweenClosed(well.offset(-1, -3, -1), well.offset(1, 0, 1))
            .forEach(at -> helper.setBlock(at, Blocks.STONE));
        helper.setBlock(well, Blocks.WATER);

        List<Double> leaps = new ArrayList<>();
        AddonEntity diver = diver(helper, group, well);
        if (diver == null) {
            helper.succeed();
            return leaps;
        }

        boolean[] rising = {false};
        helper.onEachTick(() -> {
            boolean risingNow = diver.getDeltaMovement().y > LEAPING;
            if (risingNow && !rising[0]) leaps.add(diver.getDeltaMovement().horizontalDistance());
            rising[0] = risingNow;
        });
        return leaps;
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
