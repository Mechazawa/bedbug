package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.pathfinder.Path;

import java.util.function.LongConsumer;

/**
 * The farming and carrying goals, read back through `tp:farmhand`, one group per field.
 *
 * Every group searches no more than a few blocks, so a neighbouring test's crops and containers stay
 * out of reach. A wait stated as a million seconds is one the test never sees end.
 */
public final class FarmhandGameTests {
    private static final String NO_RANDOM_TICKS = "mcaddon:gametest/no_random_ticks";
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

    /**
     * A fertilizer uses its bone meal twice a visit, and its long search cooldown keeps it from a second.
     * A random tick grows a sweet berry bush a stage at about one run in forty over the test's length,
     * so the test runs where random ticks do not.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 200, environment = NO_RANDOM_TICKS)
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

    /** `allowed_items` passes the stone in the first slot for the dirt in the second. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void aPorterTakesOnlyItsAllowedItems(GameTestHelper helper) {
        stoneThenDirt(helper, new BlockPos(3, 0, 1));
        AddonEntity farmhand = farmhand(helper, "picky_porting", STAND);
        if (farmhand == null) {
            helper.succeed();
            return;
        }

        helper.succeedWhen(() -> helper.assertTrue(farmhand.getMainHandItem().is(Items.DIRT),
            FARMHAND + " holds " + farmhand.getMainHandItem() + " and not the dirt its allowed items name."));
    }

    /** `disallowed_items` passes the stone in the first slot for the dirt in the second. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void aPorterLeavesItsDisallowedItems(GameTestHelper helper) {
        stoneThenDirt(helper, new BlockPos(3, 0, 1));
        AddonEntity farmhand = farmhand(helper, "fussy_porting", STAND);
        if (farmhand == null) {
            helper.succeed();
            return;
        }

        helper.succeedWhen(() -> helper.assertTrue(farmhand.getMainHandItem().is(Items.DIRT),
            FARMHAND + " holds " + farmhand.getMainHandItem() + " and not the dirt beside the stone it may not take."));
    }

    /** Two porters arriving at one barrel together take from it one after the other. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 200)
    public void portersTakeTurnsAtABarrel(GameTestHelper helper) {
        takeAtOneBarrel(helper, "polite_porting", apart -> helper.assertTrue(apart >= INTERACTION_TICKS - 10,
            "Two " + FARMHAND + "s took from one barrel " + apart + " ticks apart, inside one interaction time."));
    }

    /** With `allow_simultaneous_interaction` two porters take from one barrel together. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 200)
    public void portersAllowedTogetherTakeAtOnce(GameTestHelper helper) {
        takeAtOneBarrel(helper, "hasty_porting", apart -> helper.assertTrue(apart < INTERACTION_TICKS / 2,
            "Two " + FARMHAND + "s allowed together took from one barrel " + apart + " ticks apart."));
    }

    private static final int INTERACTION_TICKS = 40;

    /**
     * Two porters stand either side of a barrel holding two stones. Once both hold one, how many
     * ticks apart they took them is handed to `apart`.
     */
    private static void takeAtOneBarrel(GameTestHelper helper, String group, LongConsumer apart) {
        Container barrel = container(helper, new BlockPos(4, 0, 3));
        barrel.setItem(0, new ItemStack(Items.STONE));
        barrel.setItem(1, new ItemStack(Items.STONE));
        AddonEntity west = farmhand(helper, group, new BlockPos(2, 0, 3));
        AddonEntity east = farmhand(helper, group, new BlockPos(6, 0, 3));
        if (west == null || east == null) {
            helper.succeed();
            return;
        }

        long[] taken = {-1, -1};
        helper.onEachTick(() -> {
            long now = helper.getLevel().getGameTime();
            if (taken[0] < 0 && !west.getMainHandItem().isEmpty()) taken[0] = now;
            if (taken[1] < 0 && !east.getMainHandItem().isEmpty()) taken[1] = now;
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(taken[0] >= 0 && taken[1] >= 0, "Both " + FARMHAND + "s have not taken a stone yet.");
            apart.accept(Math.abs(taken[0] - taken[1]));
        });
    }

    /** A gold block behind a stone is out of sight, so a take goal needing sight leaves it. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 60)
    public void aTakeGoalNeedingSightLeavesABlockBehindAnother(GameTestHelper helper) {
        BlockPos gold = goldBehindStone(helper);
        AddonEntity farmhand = farmhand(helper, "sighted_taking", new BlockPos(2, 0, 2));
        if (farmhand == null) {
            helper.succeed();
            return;
        }

        helper.runAfterDelay(40, () -> {
            helper.assertBlockPresent(Blocks.GOLD_BLOCK, gold);
            helper.succeed();
        });
    }

    /** With `requires_line_of_sight` false the same gold block is taken through the stone. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 60)
    public void aTakeGoalNotNeedingSightTakesABlockBehindAnother(GameTestHelper helper) {
        BlockPos gold = goldBehindStone(helper);
        AddonEntity farmhand = farmhand(helper, "blind_taking", new BlockPos(2, 0, 2));
        if (farmhand == null) {
            helper.succeed();
            return;
        }

        helper.succeedWhen(() -> helper.assertBlockPresent(Blocks.AIR, gold));
    }

    private static BlockPos goldBehindStone(GameTestHelper helper) {
        helper.setBlock(new BlockPos(3, 0, 2), Blocks.STONE);
        BlockPos gold = new BlockPos(4, 0, 2);
        helper.setBlock(gold, Blocks.GOLD_BLOCK);
        return gold;
    }

    /**
     * An item moved after a picker set off for it: one tracking its target walks to where it lies
     * now, one that does not walks on to where it lay.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 60)
    public void aPickerTracksAMovedItemOnlyWhenItsGroupSays(GameTestHelper helper) {
        BlockPos lying = new BlockPos(6, 0, 3);
        BlockPos moved = new BlockPos(6, 0, 0);
        ItemEntity tracked = item(helper, lying);
        AddonEntity chaser = farmhand(helper, "chasing", new BlockPos(0, 0, 3));
        if (chaser == null) {
            helper.succeed();
            return;
        }

        helper.runAfterDelay(MOVED_AFTER, () -> place(helper, tracked, moved));
        helper.runAfterDelay(CHECKED_AFTER, () -> {
            helper.assertTrue(heading(chaser, helper.absolutePos(moved)),
                FARMHAND + " tracking its target is not walking to where the item lies now.");
            helper.succeed();
        });
    }

    /** Without `track_target` the walk goes on to where the item lay when the picker set off. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 60)
    public void aPickerNotTrackingWalksToWhereTheItemLay(GameTestHelper helper) {
        BlockPos lying = new BlockPos(6, 0, 3);
        ItemEntity untracked = item(helper, lying);
        AddonEntity gatherer = farmhand(helper, "gathering", new BlockPos(0, 0, 3));
        if (gatherer == null) {
            helper.succeed();
            return;
        }

        helper.runAfterDelay(MOVED_AFTER, () -> place(helper, untracked, new BlockPos(6, 0, 0)));
        helper.runAfterDelay(CHECKED_AFTER, () -> {
            helper.assertTrue(heading(gatherer, helper.absolutePos(lying)),
                FARMHAND + " not tracking its target turned towards where the item was moved to.");
            helper.succeed();
        });
    }

    /** Past the goal's start, and before the picker could reach the item. */
    private static final int MOVED_AFTER = 4;

    /** Past the walk being planned again, ten goal ticks after it set off, which is twenty game ticks. */
    private static final int CHECKED_AFTER = 30;

    private static boolean heading(AddonEntity picker, BlockPos to) {
        Path path = picker.getNavigation().getPath();
        return path != null && path.getTarget().equals(to);
    }

    /**
     * A stomper whose `search_range` is one block searches the three by three round it by drawing
     * places. Java's ring search of the same range looks only under the stomper, so the egg on the
     * diagonal is found only by the draws.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 220)
    public void aStomperWithASearchCountDrawsPlacesInItsBox(GameTestHelper helper) {
        BlockPos egg = new BlockPos(2, 0, 2);
        helper.setBlock(egg, Blocks.TURTLE_EGG);
        if (farmhand(helper, "stomping", STAND) == null) {
            helper.succeed();
            return;
        }

        helper.succeedWhen(() -> helper.assertBlockPresent(Blocks.AIR, egg));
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

    private static Container container(GameTestHelper helper, BlockPos where) {
        helper.setBlock(where, Blocks.BARREL);
        return HopperBlockEntity.getContainerAt(helper.getLevel(), helper.absolutePos(where));
    }

    private static void stoneThenDirt(GameTestHelper helper, BlockPos where) {
        Container barrel = container(helper, where);
        barrel.setItem(0, new ItemStack(Items.STONE));
        barrel.setItem(1, new ItemStack(Items.DIRT));
    }

    private static ItemEntity item(GameTestHelper helper, BlockPos where) {
        BlockPos at = helper.absolutePos(where);
        ItemEntity item = new ItemEntity(helper.getLevel(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5,
            new ItemStack(Items.DIRT), 0, 0, 0);
        helper.getLevel().addFreshEntity(item);
        return item;
    }

    private static void place(GameTestHelper helper, ItemEntity item, BlockPos where) {
        BlockPos at = helper.absolutePos(where);
        item.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
    }
}
