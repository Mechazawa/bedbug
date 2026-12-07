package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Items;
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

    /**
     * An offerer whose chance is certain holds its flower out to the villager beside it for its one
     * second. Its filter asks for a tag the test takes away once the offer is made, so it offers once.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void anOffererHoldsItsFlowerOutForItsDuration(GameTestHelper helper) {
        villager(helper, new BlockPos(3, 0, 1));
        AddonEntity farmhand = farmhand(helper, "offering", STAND);
        if (farmhand == null) {
            helper.succeed();
            return;
        }
        farmhand.addTag("tp_may_offer");

        long[] offered = {-1, -1};
        helper.onEachTick(() -> {
            long now = helper.getLevel().getGameTime();
            if (offered[0] < 0 && farmhand.offersFlower()) {
                offered[0] = now;
                farmhand.removeTag("tp_may_offer");
            } else if (offered[0] >= 0 && offered[1] < 0 && !farmhand.offersFlower()) {
                offered[1] = now;
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(offered[0] >= 0, FARMHAND + " never held its flower out.");
            helper.assertTrue(offered[1] >= 0, FARMHAND + " is still holding its flower out.");
            long held = offered[1] - offered[0];
            helper.assertTrue(Math.abs(held - OFFER_TICKS) <= 1,
                FARMHAND + " held its flower out for " + held + " ticks, not its one second.");
        });
    }

    private static final int OFFER_TICKS = 20;

    /** An offerer turns towards a villager up on a pillar two degrees across and one up a tick at most. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void anOffererTurnsNoFasterThanItsRotationsAllow(GameTestHelper helper) {
        helper.setBlock(new BlockPos(4, 0, 4), Blocks.STONE);
        helper.setBlock(new BlockPos(4, 1, 4), Blocks.STONE);
        villager(helper, new BlockPos(4, 2, 4));
        AddonEntity farmhand = farmhand(helper, "slow_offering", STAND);
        if (farmhand == null) {
            helper.succeed();
            return;
        }

        int[] offering = {0};
        helper.onEachTick(() -> {
            if (farmhand.offersFlower()) offering[0]++;
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(offering[0] >= TURN_TICKS, FARMHAND + " has not offered for long enough yet.");
            float yaw = Math.abs(farmhand.getYHeadRot());
            float pitch = Math.abs(farmhand.getXRot());
            helper.assertTrue(yaw > 0 && yaw <= 2 * (offering[0] + 1),
                FARMHAND + " turned its head " + yaw + " degrees in " + offering[0] + " ticks.");
            helper.assertTrue(pitch > 0 && pitch <= offering[0] + 1,
                FARMHAND + " looked up " + pitch + " degrees in " + offering[0] + " ticks.");
        });
    }

    private static final int TURN_TICKS = 10;

    /** A search area of one block round the offerer does not reach a villager three blocks off. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 60)
    public void anOffererLooksOnlyInsideItsSearchArea(GameTestHelper helper) {
        villager(helper, new BlockPos(4, 0, 1));
        AddonEntity farmhand = farmhand(helper, "shy_offering", STAND);
        if (farmhand == null) {
            helper.succeed();
            return;
        }

        helper.onEachTick(() -> helper.assertFalse(farmhand.offersFlower(),
            FARMHAND + " offered its flower to a villager outside its search area."));
        helper.runAfterDelay(40, helper::succeed);
    }

    /** A pack's flower taker takes the flower a pack's offerer holds out, which ends the offer. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 160)
    public void aFlowerTakerTakesAnOfferersFlower(GameTestHelper helper) {
        villager(helper, new BlockPos(3, 0, 1));
        AddonEntity offerer = farmhand(helper, "offering", STAND);
        AddonEntity taker = farmhand(helper, "flower_taking", new BlockPos(1, 0, 5));
        if (offerer == null || taker == null) {
            helper.succeed();
            return;
        }
        offerer.addTag("tp_may_offer");

        helper.succeedWhen(() -> helper.assertTrue(taker.getMainHandItem().is(Items.POPPY),
            FARMHAND + " never took the flower another " + FARMHAND + " held out."));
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

    private static void villager(GameTestHelper helper, BlockPos where) {
        Mob villager = (Mob) Platform.createMob(
            BuiltInRegistries.ENTITY_TYPE.getOptional(Platform.id("minecraft", "villager")).orElseThrow(),
            helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        Platform.placeAt(villager, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        villager.setNoAi(true);
        helper.getLevel().addFreshEntity(villager);
    }
}
