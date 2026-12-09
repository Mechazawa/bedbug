package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SculkSensorPhase;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * The goals that carry and place blocks, lay eggs, work at a station and hand items over, each read
 * back off the world through `tp:keeper`, a plain mob whose groups carry one goal each.
 */
public final class KeeperGoalGameTests {
    private static final String KEEPER = "tp:keeper";

    private static final BlockPos STAND = new BlockPos(2, 0, 2);

    /**
     * `minecraft:behavior.take_block` lifts only a block its `blocks` lists. Seven stone blocks and
     * one gold block stand around the keeper, and only the gold may go.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void aTakeBlockGoalLiftsOnlyTheBlocksItLists(GameTestHelper helper) {
        BlockPos gold = STAND.east();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (x != 0 || z != 0) helper.setBlock(STAND.offset(x, 0, z), Blocks.STONE);
            }
        }
        helper.setBlock(gold, Blocks.GOLD_BLOCK);
        AddonEntity keeper = keeper(helper, "tp:keeper_take");
        if (keeper == null) {
            helper.succeed();
            return;
        }

        helper.succeedWhen(() -> {
            helper.assertTrue(Boolean.TRUE.equals(keeper.value("tp:took")), KEEPER + " has taken no block.");
            helper.assertBlockPresent(Blocks.AIR, gold);
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    BlockPos at = STAND.offset(x, 0, z);
                    if ((x != 0 || z != 0) && !at.equals(gold)) helper.assertBlockPresent(Blocks.STONE, at);
                }
            }
            helper.assertTrue("minecraft:gold_block".equals(keeper.value("carried_block_identifier")),
                KEEPER + " carries " + keeper.value("carried_block_identifier") + " and not the gold.");
        });
    }

    /**
     * `minecraft:behavior.place_block` places nothing while `can_place` fails, then one of its
     * `randomly_placeable_blocks` in its states, carrying nothing itself, and raises `on_place`. The
     * gold entry outweighs the log and its filter never passes, so the log is the only block it may
     * place.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 120)
    public void aPlaceBlockGoalPlacesARandomBlockOnceItsFilterPasses(GameTestHelper helper) {
        AddonEntity keeper = keeper(helper, "tp:keeper_place");
        if (keeper == null) {
            helper.succeed();
            return;
        }

        helper.startSequence()
            .thenExecuteAfter(REFUSED_TICKS, () -> {
                helper.assertBlockPresent(Blocks.AIR, STAND);
                helper.assertFalse(Boolean.TRUE.equals(keeper.value("tp:placed")),
                    KEEPER + " placed a block while its can_place filter failed.");
                keeper.addTag("tp_may_place");
            })
            .thenWaitUntil(() -> {
                BlockState placed = helper.getBlockState(STAND);
                helper.assertTrue(placed.is(Blocks.OAK_LOG)
                        && placed.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.X,
                    KEEPER + " places an oak log lying along x and placed " + placed + ".");
                helper.assertTrue(Boolean.TRUE.equals(keeper.value("tp:placed")),
                    KEEPER + " placed its block and never raised on_place.");
            })
            .thenSucceed();
    }

    /** Ticks a goal checked every second tick has to place a block it is allowed to. */
    private static final int REFUSED_TICKS = 30;

    /**
     * `allow_laying_from_below` lays an egg on a gold block from underneath it. The keeper cannot
     * move, so the spot over the gold is out of its reach and only the rule lets it lay.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void aLayEggGoalAllowedFromBelowLaysFromUnderneathItsNest(GameTestHelper helper) {
        BlockPos nest = STAND.above();
        helper.setBlock(nest, Blocks.GOLD_BLOCK);
        AddonEntity keeper = keeper(helper, "tp:keeper_make_laying_from_below");
        if (keeper == null) {
            helper.succeed();
            return;
        }

        helper.succeedWhen(() -> {
            helper.assertBlockPresent(Blocks.TURTLE_EGG, nest.above());
            helper.assertTrue(Boolean.TRUE.equals(keeper.value("tp:laid")), KEEPER + " laid and never raised on_lay.");
        });
    }

    /**
     * `use_default_animation` is Java's turtle digging while it lays, which a sculk sensor beside the
     * nest hears as a vibration; with it off the same laying is silent until the egg is down. The
     * padding keeps every other test's footsteps out of the sensor's reach.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 120, padding = SENSOR_PADDING)
    public void aLayEggGoalDigsOnlyWithItsDefaultAnimation(GameTestHelper helper) {
        layingHeard(helper, "tp:keeper_make_laying", true);
    }

    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 120, padding = SENSOR_PADDING)
    public void aLayEggGoalWithoutItsDefaultAnimationLaysSilently(GameTestHelper helper) {
        layingHeard(helper, "tp:keeper_make_laying_quietly", false);
    }

    /** Further than a sculk sensor hears, from the edge of a test to the next one. */
    private static final int SENSOR_PADDING = 16;

    private static void layingHeard(GameTestHelper helper, String event, boolean heard) {
        helper.setBlock(STAND.below(), Blocks.GOLD_BLOCK);
        BlockPos sensor = STAND.east(3);
        helper.setBlock(sensor, Blocks.SCULK_SENSOR);
        AddonEntity keeper = keeper(helper, event);
        if (keeper == null) {
            helper.succeed();
            return;
        }

        boolean[] stirred = {false};
        helper.onEachTick(() -> {
            if (helper.getBlockState(STAND).is(Blocks.TURTLE_EGG)) return;
            BlockState state = helper.getBlockState(sensor);
            stirred[0] |= state.is(Blocks.SCULK_SENSOR)
                && SculkSensorBlock.getPhase(state) != SculkSensorPhase.INACTIVE;
        });
        helper.succeedWhen(() -> {
            helper.assertBlockPresent(Blocks.TURTLE_EGG, STAND);
            helper.assertTrue(stirred[0] == heard, KEEPER + (heard
                ? " laid with its default animation and the sensor beside it heard no digging."
                : " laid without its default animation and the sensor beside it heard digging."));
        });
    }

    /**
     * `minecraft:behavior.work` with `work_in_rain_tolerance` keeps working through rain that comes
     * when no more of its `active_time` ticks are left than the tolerance, and a worker stating
     * neither `can_work_in_rain` nor a tolerance stops at the first drop. The batch's own weather
     * environment keeps the rain away from every other test, and clears what an earlier batch left
     * falling, which takes a few seconds to stop. The two tests run one after the other, and each
     * stops its rain outright as it ends.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = RAIN_TEST_TICKS, skyAccess = true,
        environment = CLEAR_SKY)
    public void aWorkerKeepsWorkingInRainOnlyWithinItsTolerance(GameTestHelper helper) {
        workingInRain(helper, "working", Blocks.LECTERN);
    }

    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = RAIN_TEST_TICKS, skyAccess = true,
        environment = CLEAR_SKY, setupTicks = RAIN_TEST_TICKS + 20)
    public void aCompostingWorkerKeepsWorkingInRainOnlyWithinItsTolerance(GameTestHelper helper) {
        workingInRain(helper, "composting", Blocks.COMPOSTER);
    }

    /** A test environment of clear weather, the mod's own so that its batch runs apart. */
    private static final String CLEAR_SKY = "mcaddon:gametest/clear_sky";

    private static final int RAIN_TEST_TICKS = 400;

    /**
     * Into the tolerant worker's 200 tick shift, which with the second or so the rain takes to set
     * in leaves it fewer than its 150.
     */
    private static final int RAIN_AFTER = 60;

    private static void workingInRain(GameTestHelper helper, String goal, Block station) {
        BlockPos tolerantAt = new BlockPos(1, 0, 1);
        BlockPos strictAt = new BlockPos(1, 0, 4);
        BlockPos rainedOn = helper.absolutePos(tolerantAt.east().above());
        // The test world has more than one biome, and rain falls in none of the dry ones.
        BlockPos low = rainedOn.offset(-11, -8, -11);
        BlockPos high = rainedOn.offset(11, 8, 11);
        MinecraftServer server = helper.getLevel().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "fillbiome "
            + low.getX() + " " + low.getY() + " " + low.getZ() + " "
            + high.getX() + " " + high.getY() + " " + high.getZ() + " minecraft:plains");
        helper.setBlock(tolerantAt.east(), station);
        helper.setBlock(strictAt.east(), station);
        AddonEntity[] keepers = new AddonEntity[2];
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertFalse(helper.getLevel().isRainingAt(rainedOn),
                "The rain of an earlier test is still falling."))
            .thenExecute(() -> {
                keepers[0] = keeper(helper, "tp:keeper_make_" + goal + "_tolerant", tolerantAt);
                keepers[1] = keeper(helper, "tp:keeper_make_" + goal + "_strict", strictAt);
            })
            .thenWaitUntil(() -> {
                for (AddonEntity keeper : keepers) {
                    helper.assertTrue(keeper == null || Boolean.TRUE.equals(keeper.value("tp:arrived")),
                        KEEPER + " never reached its station.");
                }
            })
            .thenExecuteAfter(RAIN_AFTER, () -> {
                helper.assertTrue(keepers[0] == null || working(keepers[0]) && working(keepers[1]),
                    KEEPER + " stopped working under a clear sky.");
                Platform.setWeather(helper.getLevel(), true, false, RAIN_TICKS);
            })
            .thenWaitUntil(() -> helper.assertTrue(keepers[0] == null || helper.getLevel().isRainingAt(rainedOn),
                "No rain falls on the station."))
            .thenExecuteAfter(RAIN_NOTICED, () -> {
                if (keepers[0] == null) return;
                helper.assertTrue(working(keepers[0]),
                    KEEPER + " stopped in rain with fewer ticks of its shift left than its tolerance.");
                helper.assertFalse(working(keepers[1]), KEEPER + " that may not work in rain kept working in it.");
            })
            .thenExecute(() -> {
                // Rain still easing off as the batch ends reads as rain to the environment, which
                // would then set it falling again for the batches after.
                Platform.setWeather(helper.getLevel(), false, false, RAIN_TICKS);
                helper.getLevel().setRainLevel(0f);
                helper.getLevel().setThunderLevel(0f);
            })
            .thenSucceed();
    }

    private static final int RAIN_TICKS = 6000;

    /** Past the tick a goal is next asked whether it may go on, once the rain has set in. */
    private static final int RAIN_NOTICED = 6;

    private static boolean working(AddonEntity keeper) {
        return keeper.runningGoals().stream().anyMatch(goal -> goal.startsWith("WorkGoal"));
    }

    /**
     * `goal_cooldown` holds a worker away from its station for that many ticks after a shift ends.
     * Without it the worker comes back as soon as the goal next looks for a station, about ten
     * seconds on.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 700)
    public void aWorkerRestsItsGoalCooldownBetweenShifts(GameTestHelper helper) {
        workingAgain(helper, "working", Blocks.LECTERN);
    }

    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 700)
    public void aCompostingWorkerRestsItsGoalCooldownBetweenShifts(GameTestHelper helper) {
        workingAgain(helper, "composting", Blocks.COMPOSTER);
    }

    /** Past the station search's ten seconds after a 20 tick shift, inside the 400 tick cooldown. */
    private static final int STILL_RESTING = 300;

    private static void workingAgain(GameTestHelper helper, String goal, Block station) {
        helper.setBlock(STAND.east(), station);
        AddonEntity keeper = keeper(helper, "tp:keeper_make_" + goal + "_cooling");
        if (keeper == null) {
            helper.succeed();
            return;
        }

        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(Boolean.TRUE.equals(keeper.value("tp:arrived")),
                KEEPER + " never reached its station."))
            .thenExecute(() -> keeper.setValue("tp:arrived", false))
            .thenExecuteAfter(STILL_RESTING, () -> helper.assertFalse(Boolean.TRUE.equals(keeper.value("tp:arrived")),
                KEEPER + " came back to work inside its goal cooldown."))
            .thenWaitUntil(() -> helper.assertTrue(Boolean.TRUE.equals(keeper.value("tp:arrived")),
                KEEPER + " never came back to work after its goal cooldown."))
            .thenSucceed();
    }

    /**
     * A worker stating no `speed_multiplier` walks to its station at Mojang's default of 0.5. The
     * keeper has no speed of its own, so it stands still while the move control keeps the speed the
     * goal asked for.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void aWorkerWalksAtTheDefaultSpeedMultiplier(GameTestHelper helper) {
        walkingToWork(helper, "working", Blocks.LECTERN);
    }

    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void aCompostingWorkerWalksAtTheDefaultSpeedMultiplier(GameTestHelper helper) {
        walkingToWork(helper, "composting", Blocks.COMPOSTER);
    }

    private static void walkingToWork(GameTestHelper helper, String goal, Block station) {
        helper.setBlock(STAND.east(3), station);
        AddonEntity keeper = keeper(helper, "tp:keeper_make_" + goal + "_default_speed");
        if (keeper == null) {
            helper.succeed();
            return;
        }

        helper.succeedWhen(() -> {
            helper.assertTrue(working(keeper), KEEPER + " has not started its walk to work.");
            helper.assertTrue(Math.abs(keeper.getMoveControl().getSpeedModifier() - DEFAULT_WORK_SPEED) < 1.0E-6,
                KEEPER + " walks to work at " + keeper.getMoveControl().getSpeedModifier()
                    + " instead of " + DEFAULT_WORK_SPEED + ".");
        });
    }

    private static final double DEFAULT_WORK_SPEED = 0.5;

    /** `block_interaction_max` caps how many visits a composting shift makes to the composter. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 300)
    public void aCompostingWorkerVisitsTheComposterNoMoreOftenThanItMayInteract(GameTestHelper helper) {
        visitingComposter(helper, "twice", SEEDS, 0, 100, (keeper, level) ->
            helper.assertTrue(seedsOf(keeper) == SEEDS - 2 * PER_USE,
                KEEPER + " composted " + (SEEDS - seedsOf(keeper)) + " seeds in two visits of " + PER_USE + "."));
    }

    /** `items_per_use_max` caps the seeds one visit puts in. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 300)
    public void aCompostingWorkerFillsNoMoreItemsAVisitThanItMay(GameTestHelper helper) {
        visitingComposter(helper, "budget", SEEDS, 0, 100, (keeper, level) ->
            helper.assertTrue(seedsOf(keeper) == SEEDS - PER_USE,
                KEEPER + " composted " + (SEEDS - seedsOf(keeper)) + " seeds in a visit of " + PER_USE + "."));
    }

    /** `min_item_count` keeps that many of a kind out of the composter. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 300)
    public void aCompostingWorkerKeepsItsMinimumItemCount(GameTestHelper helper) {
        visitingComposter(helper, "reserve", 12, 0, 100, (keeper, level) ->
            helper.assertTrue(seedsOf(keeper) == 10,
                KEEPER + " holds " + seedsOf(keeper) + " seeds of 12 and keeps 10."));
    }

    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 300)
    public void aCompostingWorkerWithoutCanFillComposterFillsNothing(GameTestHelper helper) {
        visitingComposter(helper, "nofill", SEEDS, 0, 100, (keeper, level) ->
            helper.assertTrue(seedsOf(keeper) == SEEDS, KEEPER + " composted seeds with can_fill_composter off."));
    }

    /** A full composter is emptied by default, and left full when `can_empty_composter` is off. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 300)
    public void aCompostingWorkerEmptiesAFullComposter(GameTestHelper helper) {
        visitingComposter(helper, "emptying", 0, FULL, 100, (keeper, level) ->
            helper.assertTrue(level == 0, KEEPER + " left the full composter at level " + level + "."));
    }

    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 300)
    public void aCompostingWorkerWithoutCanEmptyComposterLeavesItFull(GameTestHelper helper) {
        visitingComposter(helper, "noemptying", SEEDS, FULL, 100, (keeper, level) -> {
            helper.assertTrue(level == FULL, KEEPER + " emptied the composter with can_empty_composter off.");
            helper.assertTrue(seedsOf(keeper) == SEEDS, KEEPER + " filled a full composter.");
        });
    }

    /** With `use_block_min` and `use_block_max` at their 100 and 200 the first visit is not at once. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 400)
    public void aCompostingWorkerWaitsItsUseIntervalBeforeTheFirstVisit(GameTestHelper helper) {
        BlockPos composter = STAND.east();
        helper.setBlock(composter, Blocks.COMPOSTER);
        AddonEntity keeper = keeper(helper, "tp:keeper_make_composting_slow");
        if (keeper == null) {
            helper.succeed();
            return;
        }

        keeper.stock().slots().setItem(0, new ItemStack(Items.WHEAT_SEEDS, SEEDS));
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(Boolean.TRUE.equals(keeper.value("tp:arrived")),
                KEEPER + " never reached its station."))
            .thenExecuteAfter(SHORT_OF_INTERVAL, () -> helper.assertTrue(seedsOf(keeper) == SEEDS,
                KEEPER + " composted before its use interval was up."))
            .thenWaitUntil(() -> helper.assertTrue(seedsOf(keeper) < SEEDS,
                KEEPER + " never composted within its use interval."))
            .thenSucceed();
    }

    /** A stated `use_block_min` and `use_block_max` of 5 brings the first visit well before the default 100. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 300)
    public void aCompostingWorkerWithAShortUseIntervalVisitsAtOnce(GameTestHelper helper) {
        visitingComposter(helper, "quick", SEEDS, 0, SHORT_OF_INTERVAL, (keeper, level) ->
            helper.assertTrue(seedsOf(keeper) < SEEDS,
                KEEPER + " had not composted " + SHORT_OF_INTERVAL + " ticks into a use interval of 5."));
    }

    /** A stated interval of 300 holds the visit back past the 200 ticks the default never exceeds. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 500)
    public void aCompostingWorkerWithALongUseIntervalHoldsTheVisitBack(GameTestHelper helper) {
        visitingComposter(helper, "long", SEEDS, 0, 250, (keeper, level) ->
            helper.assertTrue(seedsOf(keeper) == SEEDS,
                KEEPER + " composted within 250 ticks of a use interval of 300."));
    }

    private static final int SEEDS = 30;
    private static final int PER_USE = 3;
    private static final int FULL = 8;

    /** Under the 100 ticks of the shortest default interval. */
    private static final int SHORT_OF_INTERVAL = 60;

    /**
     * Sets the composter to a level, gives the keeper seeds, waits for it to arrive and a hundred
     * ticks of its 20 tick visits, and hands the seeds left and the composter's level to the check.
     */
    private static void visitingComposter(GameTestHelper helper, String goal, int seeds, int level, int after,
                                          BiConsumer<AddonEntity, Integer> check) {
        BlockPos composter = STAND.east();
        helper.setBlock(composter, Blocks.COMPOSTER.defaultBlockState().setValue(ComposterBlock.LEVEL, level));
        AddonEntity keeper = keeper(helper, "tp:keeper_make_composting_" + goal);
        if (keeper == null) {
            helper.succeed();
            return;
        }

        if (seeds > 0) keeper.stock().slots().setItem(0, new ItemStack(Items.WHEAT_SEEDS, seeds));
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(Boolean.TRUE.equals(keeper.value("tp:arrived")),
                KEEPER + " never reached its station."))
            .thenExecuteAfter(after, () -> check.accept(keeper,
                helper.getBlockState(composter).getValue(ComposterBlock.LEVEL)))
            .thenSucceed();
    }

    private static int seedsOf(AddonEntity keeper) {
        return keeper.stock().slots().getItem(0).getCount();
    }


    /**
     * `sound_delay_min` and `sound_delay_max` space the sounds a worker makes at its station, which
     * at a lectern are the sounds of Java's librarian at work.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 200)
    public void aWorkerMakesItsWorkSoundAtTheIntervalItStates(GameTestHelper helper) {
        helper.setBlock(STAND.east(), Blocks.LECTERN);
        Listener listener = Listener.join(helper, STAND.west(2));
        AddonEntity keeper = keeper(helper, "tp:keeper_make_working_aloud");
        if (keeper == null) {
            listener.leave();
            helper.succeed();
            return;
        }

        helper.succeedWhen(() -> {
            List<Long> heard = listener.heard("minecraft:entity.villager.work_librarian", keeper);
            helper.assertTrue(heard.size() >= WORK_SOUNDS,
                KEEPER + " works for 100 ticks with a sound every 8 to 12 and made " + heard.size() + ".");
            for (int i = 1; i < heard.size(); i++) {
                long gap = heard.get(i) - heard.get(i - 1);
                helper.assertTrue(gap >= 8 && gap <= 12,
                    KEEPER + " makes its work sound every 8 to 12 ticks and left " + gap + " between two.");
            }
            listener.leave();
        });
    }

    /** The sounds a 100 tick shift with a sound every 8 to 12 ticks makes at the least. */
    private static final int WORK_SOUNDS = 7;

    /** `minecraft:behavior.go_and_give_items_to_owner` makes its `throw_sound` as it throws. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void anEntityGivingItsOwnerAnItemMakesItsThrowSound(GameTestHelper helper) {
        Listener owner = Listener.join(helper, STAND.west(2));
        AddonEntity keeper = keeper(helper, "tp:keeper_make_giving");
        if (keeper == null) {
            owner.leave();
            helper.succeed();
            return;
        }

        keeper.setOwner(owner.player);
        keeper.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.APPLE));
        thrownAloud(helper, keeper, owner);
    }

    /** `minecraft:behavior.go_and_give_items_to_noteblock` makes its `throw_sound` as it throws. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void anEntityGivingANoteBlockAnItemMakesItsThrowSound(GameTestHelper helper) {
        helper.setBlock(STAND.east(2), Blocks.NOTE_BLOCK);
        Listener listener = Listener.join(helper, STAND.west(2));
        AddonEntity keeper = keeper(helper, "tp:keeper_make_delivering");
        if (keeper == null) {
            listener.leave();
            helper.succeed();
            return;
        }

        keeper.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.APPLE));
        thrownAloud(helper, keeper, listener);
    }

    private static void thrownAloud(GameTestHelper helper, AddonEntity keeper, Listener listener) {
        helper.succeedWhen(() -> {
            helper.assertTrue(keeper.getMainHandItem().isEmpty(), KEEPER + " still holds its apple.");
            helper.assertFalse(listener.heard("tp:keeper.thrown", keeper).isEmpty(),
                KEEPER + " threw its apple without its item_thrown sound.");
            listener.leave();
        });
    }

    /** `minecraft:behavior.go_and_give_items_to_noteblock` runs to the note block at its `run_speed`. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void anEntityRunsToANoteBlockAtItsRunSpeed(GameTestHelper helper) {
        helper.setBlock(STAND.east(8), Blocks.NOTE_BLOCK);
        AddonEntity keeper = keeper(helper, "tp:keeper_make_delivering");
        if (keeper == null) {
            helper.succeed();
            return;
        }

        keeper.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.APPLE));
        helper.succeedWhen(() -> {
            helper.assertTrue(keeper.runningGoals().stream().anyMatch(goal -> goal.startsWith("NoteblockGoal")),
                KEEPER + " never set off for the note block.");
            helper.assertTrue(keeper.getMoveControl().getSpeedModifier() == RUN_SPEED,
                KEEPER + " runs to the note block at " + RUN_SPEED + " and runs at "
                    + keeper.getMoveControl().getSpeedModifier() + ".");
        });
    }

    private static final double RUN_SPEED = 2.5;

    /**
     * A player with no client, joined through a connection whose far end is a queue, which hears
     * every sound the server sends near it and every sound the server tells it to stop, and sees
     * every particle it is sent.
     */
    record Listener(ServerPlayer player, EmbeddedChannel channel, Map<String, List<Heard>> sounds,
        List<String> stopped, List<ClientboundLevelParticlesPacket> particles) {
        static Listener join(GameTestHelper helper, BlockPos at) {
            MinecraftServer server = helper.getLevel().getServer();
            GameProfile profile = new GameProfile(UUID.randomUUID(), "Listener");
            ServerPlayer player =
                new ServerPlayer(server, helper.getLevel(), profile, ClientInformation.createDefault());
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            EmbeddedChannel channel = new EmbeddedChannel(connection);
            server.getPlayerList()
                .placeNewPlayer(connection, player, CommonListenerCookie.createInitial(profile, false));
            BlockPos spot = helper.absolutePos(at);
            Platform.placeAt(player, spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0f, 0f);
            player.setGameMode(GameType.SPECTATOR);
            Listener listener = new Listener(player, channel, new HashMap<>(), new ArrayList<>(), new ArrayList<>());
            helper.onEachTick(() -> listener.drain(helper.getLevel().getGameTime()));
            return listener;
        }

        private static final double NEAR = 2;

        private record Heard(long when, Vec3 at) {
        }

        /**
         * The game times at which the server sent this player a sound made by the entity, oldest
         * first. Tests run side by side, so a sound from further off is another test's.
         */
        List<Long> heard(String sound, Entity maker) {
            return sounds.getOrDefault(sound, List.of()).stream()
                .filter(heard -> heard.at.distanceTo(maker.position()) < NEAR)
                .map(Heard::when)
                .toList();
        }

        /** The game times at which the server sent this player a sound made inside the box, oldest first. */
        List<Long> heard(String sound, net.minecraft.world.phys.AABB within) {
            return sounds.getOrDefault(sound, List.of()).stream()
                .filter(heard -> within.contains(heard.at))
                .map(Heard::when)
                .toList();
        }

        void leave() {
            player.level().getServer().getPlayerList().remove(player);
        }

        private void drain(long now) {
            Object packet;
            while ((packet = channel.readOutbound()) != null) {
                if (packet instanceof ClientboundSoundPacket sound) {
                    sounds.computeIfAbsent(sound.getSound().value().location().toString(), key -> new ArrayList<>())
                        .add(new Heard(now, new Vec3(sound.getX(), sound.getY(), sound.getZ())));
                } else if (packet instanceof ClientboundStopSoundPacket stop && stop.getName() != null) {
                    stopped.add(stop.getName().toString());
                } else if (packet instanceof ClientboundLevelParticlesPacket particle) {
                    particles.add(particle);
                }
            }
        }
    }

    private static AddonEntity keeper(GameTestHelper helper, String event) {
        return keeper(helper, event, STAND);
    }

    private static AddonEntity keeper(GameTestHelper helper, String event, BlockPos at) {
        AddonEntity keeper = BehaviourGameTests.spawn(helper, KEEPER, at);
        if (keeper == null) return null;

        keeper.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
        EntityEvents.trigger(keeper, event, null, ServerHooks.state());
        keeper.setNoAi(false);
        return keeper;
    }
}
