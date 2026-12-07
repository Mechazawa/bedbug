package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;

/**
 * The farming and carrying goals, read back through `tp:farmhand`, one group per field.
 *
 * Every group searches no more than a few blocks, so a neighbouring test's crops and containers stay
 * out of reach. A wait stated as a million seconds is one the test never sees end.
 */
public final class FarmhandGameTests {
    private static final String FARMHAND = "tp:farmhand";
    private static final BlockPos STAND = new BlockPos(1, 0, 1);

    /** With no wait before the first search, after a failed one or after a reap, each crop goes as it ripens. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 200)
    public void aHarvesterWithNoWaitsTakesEachCropAsItRipens(GameTestHelper helper) {
        AddonEntity farmhand = farmhand(helper, "hasty_harvesting", STAND);
        if (farmhand == null) {
            helper.succeed();
            return;
        }

        BlockPos first = new BlockPos(3, 0, 1);
        BlockPos second = new BlockPos(1, 0, 3);
        helper.startSequence()
            .thenExecuteAfter(10, () -> ripeWheat(helper, first))
            .thenWaitUntil(() -> helper.assertBlockPresent(Blocks.AIR, first))
            .thenExecute(() -> ripeWheat(helper, second))
            .thenWaitUntil(() -> helper.assertBlockPresent(Blocks.AIR, second))
            .thenSucceed();
    }

    /** A first search held up to a million seconds leaves a ripe crop beside the harvester alone. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 120)
    public void aHarvesterWaitsBeforeItsFirstSearch(GameTestHelper helper) {
        BlockPos crop = new BlockPos(3, 0, 1);
        ripeWheat(helper, crop);
        if (farmhand(helper, "slow_harvesting", STAND) == null) {
            helper.succeed();
            return;
        }

        helper.runAfterDelay(100, () -> {
            helper.assertBlockPresent(Blocks.WHEAT, crop);
            helper.succeed();
        });
    }

    /** After a search that found nothing the harvester waits its search cooldown, past a crop ripening. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 120)
    public void aHarvesterWaitsItsSearchCooldownAfterFindingNothing(GameTestHelper helper) {
        if (farmhand(helper, "patient_harvesting", STAND) == null) {
            helper.succeed();
            return;
        }

        BlockPos crop = new BlockPos(3, 0, 1);
        helper.runAfterDelay(10, () -> ripeWheat(helper, crop));
        helper.runAfterDelay(100, () -> {
            helper.assertBlockPresent(Blocks.WHEAT, crop);
            helper.succeed();
        });
    }

    /** After a reap the harvester waits `seconds_until_new_task`, so of two ripe crops one stays. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 200)
    public void aHarvesterRestsAfterAReap(GameTestHelper helper) {
        BlockPos first = new BlockPos(3, 0, 1);
        BlockPos second = new BlockPos(1, 0, 3);
        ripeWheat(helper, first);
        ripeWheat(helper, second);
        if (farmhand(helper, "resting_harvesting", STAND) == null) {
            helper.succeed();
            return;
        }

        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(standing(helper, first) != standing(helper, second),
                FARMHAND + " has reaped neither crop."))
            .thenExecuteAfter(80, () -> helper.assertTrue(standing(helper, first) != standing(helper, second),
                FARMHAND + " reaped a second crop inside its million second rest."))
            .thenSucceed();
    }

    /** A fertilizer uses its bone meal twice a visit, and its long search cooldown keeps it from a second. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 200)
    public void aFertilizerUsesItsBlockNoMoreThanItsMostUses(GameTestHelper helper) {
        BlockPos bush = new BlockPos(3, 0, 1);
        berryBush(helper, bush);
        if (farmhand(helper, "sparing_fertilizing", STAND) == null) {
            helper.succeed();
            return;
        }

        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(age(helper, bush) >= 2, FARMHAND + " has not fertilized twice."))
            .thenExecuteAfter(60, () -> helper.assertTrue(age(helper, bush) == 2,
                FARMHAND + " fertilized the bush to age " + age(helper, bush) + ", past two uses."))
            .thenSucceed();
    }

    /** With no search cooldown a fertilizer using its block once a visit comes back until the bush is grown. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 200)
    public void aFertilizerWithNoSearchCooldownComesBack(GameTestHelper helper) {
        BlockPos bush = new BlockPos(3, 0, 1);
        berryBush(helper, bush);
        if (farmhand(helper, "tireless_fertilizing", STAND) == null) {
            helper.succeed();
            return;
        }

        helper.succeedWhen(() -> helper.assertTrue(age(helper, bush) == SweetBerryBushBlock.MAX_AGE,
            FARMHAND + " fertilized the bush to age " + age(helper, bush) + " only."));
    }

    private static AddonEntity farmhand(GameTestHelper helper, String group, BlockPos where) {
        AddonEntity mob = BehaviourGameTests.spawn(helper, FARMHAND, where);
        if (mob == null) return null;

        EntityEvents.trigger(mob, "tp:farmhand_" + group + "_on", null, ServerHooks.state());
        mob.setNoAi(false);
        return mob;
    }

    private static void ripeWheat(GameTestHelper helper, BlockPos where) {
        helper.setBlock(where.below(), Blocks.FARMLAND);
        helper.setBlock(where, ((CropBlock) Blocks.WHEAT).getStateForAge(((CropBlock) Blocks.WHEAT).getMaxAge()));
    }

    private static boolean standing(GameTestHelper helper, BlockPos crop) {
        return helper.getBlockState(crop).is(Blocks.WHEAT);
    }

    private static void berryBush(GameTestHelper helper, BlockPos where) {
        helper.setBlock(where.below(), Blocks.DIRT);
        helper.setBlock(where, Blocks.SWEET_BERRY_BUSH);
    }

    private static int age(GameTestHelper helper, BlockPos bush) {
        return helper.getBlockState(bush).getValue(SweetBerryBushBlock.AGE);
    }
}
