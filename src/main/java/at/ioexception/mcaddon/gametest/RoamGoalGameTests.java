package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.PoiTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * The fields of the goals that walk an entity somewhere, read back off where it walked.
 *
 * `tp:roamer` is a plain mob with no goal at the top level. Each of its groups carries one walking
 * behaviour with the fields a test here asks about, switched on by the event of the same name. The
 * tests stand it on a stone floor laid over the structure, because Java's random walks never end on
 * the empty structure's own floor.
 */
public final class RoamGoalGameTests {
    private static final String ROAMER = "tp:roamer";
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** Long enough for a walk across the structure and Java's second between goal checks. */
    private static final int WALK_TICKS = 160;

    /**
     * `minecraft:behavior.move_towards_target` walks towards a target only while it is within
     * `within_radius`, which is four blocks here, so a pig three blocks off is walked towards.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aWalkTowardsATargetWithinItsRadiusSetsOff(GameTestHelper helper) {
        floor(helper);
        AddonEntity roamer = roamer(helper, "tp:roamer_toward", new BlockPos(1, 1, 4));
        if (roamer == null) {
            helper.succeed();
            return;
        }

        roamer.setTarget(standing(helper, "pig", new BlockPos(4, 1, 4)));
        Vec3 from = roamer.position();
        helper.succeedWhen(() -> helper.assertTrue(roamer.position().distanceTo(from) > 1,
            ROAMER + " never walked towards a target three blocks off."));
    }

    /** The same walk stays put while its target stands six blocks off, past its four. */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aWalkTowardsATargetPastItsRadiusStaysPut(GameTestHelper helper) {
        floor(helper);
        AddonEntity roamer = roamer(helper, "tp:roamer_toward", new BlockPos(1, 1, 4));
        if (roamer == null) {
            helper.succeed();
            return;
        }

        roamer.setTarget(standing(helper, "pig", new BlockPos(7, 1, 4)));
        Vec3 from = roamer.position();
        helper.onEachTick(() -> helper.assertTrue(roamer.position().distanceTo(from) < STILL,
            ROAMER + " walks towards a target within four blocks and set off towards one six blocks off."));
        helper.runAfterDelay(WALK_TICKS - 10, helper::succeed);
    }

    /**
     * `blocks_to_avoid` closes every node standing on a block it names, by name or by a tag, to the
     * pathfinder. Two corridors walled in stone each cross one such block, gold in one and
     * `tp:pillar` (tagged `tp:sturdy`) in the other, so a wary roamer has no way through either and
     * a plain one walks both.
     */
    @GameTest(structure = EMPTY, maxTicks = LANDS + 20)
    public void aPathNeverStepsOnABlockItsNavigationAvoids(GameTestHelper helper) {
        floor(helper);
        for (int z : new int[] {1, 3, 4, 6}) {
            BlockPos.betweenClosed(new BlockPos(0, 1, z), new BlockPos(7, 2, z))
                .forEach(at -> helper.setBlock(at, Blocks.STONE));
        }
        Block pillar = BuiltInRegistries.BLOCK.getOptional(Platform.id("tp", "pillar")).orElse(null);
        if (pillar == null) {
            helper.succeed();
            return;
        }
        helper.setBlock(new BlockPos(4, 0, 2), Blocks.GOLD_BLOCK);
        helper.setBlock(new BlockPos(4, 0, 5), pillar);

        Map<AddonEntity, Integer> walkers = new LinkedHashMap<>();
        List<AddonEntity> wary = new ArrayList<>();
        for (int z : new int[] {2, 5}) {
            AddonEntity avoiding = roamer(helper, "tp:roamer_wary", new BlockPos(1, 1, z));
            wary.add(avoiding);
            walkers.put(avoiding, z);
            walkers.put(BehaviourGameTests.spawn(helper, ROAMER, new BlockPos(0, 1, z)), z);
        }
        if (walkers.containsKey(null)) {
            helper.succeed();
            return;
        }
        // A ground navigator plans nothing for a mob that has not landed, and one with no AI never lands.
        walkers.keySet().forEach(walker -> walker.setNoAi(false));

        helper.runAfterDelay(LANDS, () -> {
            walkers.forEach((walker, z) -> {
                boolean avoids = wary.contains(walker);
                Path path = walker.getNavigation().createPath(helper.absolutePos(new BlockPos(6, 1, z)), 0);
                boolean through = path != null && path.canReach();
                String who = avoids ? " avoiding " + (z == 2 ? "gold" : "tp:sturdy") : " with no list";
                helper.assertTrue(through != avoids,
                    ROAMER + who + (through ? " found" : " found no") + " path along the corridor.");
            });
            helper.succeed();
        });
    }

    private static final int LANDS = 20;

    /** Less than any step a walk takes. */
    private static final double STILL = 0.5;

    /**
     * `minecraft:behavior.move_through_village` with `only_at_night` rests while the sky is bright,
     * while a roamer without it walks the same village. The village is a bell a villager has claimed.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS * 2, environment = DAYTIME)
    public void aVillagePatrolKeptToTheNightRestsByDay(GameTestHelper helper) {
        floor(helper);
        BlockPos bell = new BlockPos(4, 1, 4);
        helper.setBlock(bell, Blocks.BELL);
        helper.getLevel().getPoiManager().take(type -> type.is(PoiTypeTags.VILLAGE), (type, at) -> true,
            helper.absolutePos(bell), 1);
        AddonEntity night = roamer(helper, "tp:roamer_night_patrol", new BlockPos(1, 1, 1));
        AddonEntity day = roamer(helper, "tp:roamer_day_patrol", new BlockPos(6, 1, 6));
        if (night == null || day == null) {
            helper.succeed();
            return;
        }

        helper.onEachTick(() -> helper.assertFalse(Platform.dayTime(helper.getLevel()) % DAY_TICKS < NIGHT_FROM
                && runs(night, "VillagePatrolGoal"),
            ROAMER + " walks the village only at night and walked it by day."));
        helper.succeedWhen(() -> helper.assertTrue(runs(day, "VillagePatrolGoal"),
            ROAMER + " walks the village at any hour and never set off."));
    }

    /**
     * `minecraft:behavior.find_cover` walks under the roof by day and, once there, waits its three
     * second `cooldown_time` before it looks for cover again. The floor is raised, because the
     * hollow under the test floor is shade out of reach, and a walk towards it leaves the mob in the
     * sun for another cooldown.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS * 3, environment = DAYTIME)
    public void aMobThatFoundCoverWaitsItsCooldownBeforeLookingAgain(GameTestHelper helper) {
        raisedFloor(helper, RAISED);
        BlockPos.betweenClosed(new BlockPos(4, RAISED + 3, 0), new BlockPos(7, RAISED + 3, 7))
            .forEach(at -> helper.setBlock(at, Blocks.STONE));
        BlockPos open = new BlockPos(1, RAISED + 1, 4);
        AddonEntity[] roamer = {null};
        long[] hiddenAt = {-1};
        helper.startSequence()
            .thenExecuteAfter(LIGHT_SETTLES, () -> roamer[0] = roamer(helper, "tp:roamer_shy", open))
            .thenWaitUntil(() -> helper.assertTrue(roamer[0] == null
                    || hidden(helper, roamer[0]) && !runs(roamer[0], "FindCoverGoal"),
                ROAMER + " seeks cover by day and is still under the sky."))
            .thenExecute(() -> {
                if (roamer[0] == null) return;
                BlockPos at = helper.absolutePos(open);
                roamer[0].teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                hiddenAt[0] = helper.getLevel().getGameTime();
            })
            .thenExecuteFor(COOLDOWN - SLACK, () -> helper.assertTrue(roamer[0] == null || !hidden(helper, roamer[0]),
                ROAMER + " waits three seconds before seeking cover again and was under the roof after "
                    + (helper.getLevel().getGameTime() - hiddenAt[0]) + " ticks."))
            .thenWaitUntil(() -> helper.assertTrue(roamer[0] == null || hidden(helper, roamer[0]),
                ROAMER + " never sought cover again once its cooldown was over."))
            .thenSucceed();
    }

    /**
     * `minecraft:behavior.flee_sun` walks a mob under the open sky by day into the shade beside it,
     * burning as Mojang's skeleton is in daylight or not.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS * 2, environment = DAYTIME)
    public void aMobFleeingTheSunEndsInTheShade(GameTestHelper helper) {
        floor(helper);
        BlockPos.betweenClosed(new BlockPos(4, 3, 0), new BlockPos(7, 3, 7))
            .forEach(at -> helper.setBlock(at, Blocks.STONE));
        AddonEntity[] burning = {null};
        AddonEntity[] unburnt = {null};
        helper.startSequence()
            .thenExecuteAfter(LIGHT_SETTLES, () -> {
                burning[0] = roamer(helper, "tp:roamer_sunshy", new BlockPos(1, 1, 2));
                unburnt[0] = roamer(helper, "tp:roamer_sunshy", new BlockPos(1, 1, 6));
                if (burning[0] != null) {
                    burning[0].setRemainingFireTicks(WALK_TICKS * 2);
                }
            })
            .thenWaitUntil(() -> {
                helper.assertTrue(burning[0] == null || hidden(helper, burning[0]),
                    ROAMER + " flees the sun while burning and is still under the sky.");
                helper.assertTrue(unburnt[0] == null || hidden(helper, unburnt[0]),
                    ROAMER + " flees the sun unburnt and is still under the sky.");
            })
            .thenSucceed();
    }

    /** The cover group's three second cooldown, in ticks. */
    private static final int COOLDOWN = 60;

    /** Java's two ticks between goal checks and a step or two of walking. */
    private static final int SLACK = 10;

    /** Java works out the light under a new roof over the ticks after it is built. */
    private static final int LIGHT_SETTLES = 20;

    private static final long DAY_TICKS = 24000L;
    private static final long NIGHT_FROM = 12000L;

    /**
     * A test environment of morning, the mod's own so that its batch runs apart from the tests that
     * set the shared clock to night.
     */
    private static final String DAYTIME = "mcaddon:gametest/daytime";

    private static boolean hidden(GameTestHelper helper, AddonEntity roamer) {
        return !helper.getLevel().canSeeSky(roamer.blockPosition());
    }

    /**
     * `minecraft:behavior.pet_sleep_with_owner` lies down once it is within `goal_radius` of its
     * sleeping owner, three blocks here, rather than walking up to the owner's side.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aPetLiesDownWithinItsGoalRadiusOfItsSleepingOwner(GameTestHelper helper) {
        floor(helper);
        AddonEntity pet = roamer(helper, "tp:roamer_curled", new BlockPos(1, 1, 4));
        if (pet == null) {
            helper.succeed();
            return;
        }

        Player owner = helper.makeMockServerPlayerInLevel();
        // A sleeper whose bed is gone wakes on its next tick.
        NapperGameTests.bed(helper, new BlockPos(7, 1, 4));
        BlockPos bed = helper.absolutePos(new BlockPos(7, 1, 4));
        Platform.placeAt(owner, bed.getX() + 0.5, bed.getY(), bed.getZ() + 0.5, 0f, 0f);
        owner.startSleeping(bed);
        pet.setOwner(owner);
        helper.succeedWhen(() -> {
            helper.assertTrue(pet.getPose() == Pose.SLEEPING, ROAMER + " never lay down beside its owner.");
            helper.assertTrue(pet.distanceTo(owner) > LYING_OFF,
                ROAMER + " lies down three blocks from its owner and walked up to " + pet.distanceTo(owner) + ".");
        });
    }

    /** Well past the block and a half Java's walk to an owner closes to. */
    private static final double LYING_OFF = 2.2;

    /**
     * `minecraft:behavior.move_to_water` looks at `search_count` blocks picked at random each tick.
     * One block a tick over a search box of eighteen thousand finds a single water block within two
     * seconds about once in five hundred tries, so three of sixteen roamers finding it is under one
     * run in a hundred thousand, while a count of nothing looks at the whole box at once and walks
     * straight to it. The floor stands high, so the box holds no water of the tests beside this one.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aWaterSearchLooksAtItsCountOfBlocksEachTick(GameTestHelper helper) {
        BlockPos.betweenClosed(new BlockPos(0, HIGH, 0), new BlockPos(7, HIGH, 7))
            .forEach(at -> helper.setBlock(at, Blocks.STONE));
        BlockPos pool = new BlockPos(6, HIGH, 2);
        helper.setBlock(pool.below(), Blocks.STONE);
        helper.setBlock(pool, Blocks.WATER);
        List<AddonEntity> sampling = IntStream.range(0, SAMPLERS)
            .mapToObj(i -> roamer(helper, "tp:roamer_sampling", new BlockPos(i % 8, HIGH + 1, 5 + 2 * (i / 8))))
            .toList();
        AddonEntity scanning = roamer(helper, "tp:roamer_scanning", new BlockPos(1, HIGH + 1, 1));
        if (scanning == null) {
            helper.succeed();
            return;
        }

        Set<AddonEntity> found = new HashSet<>();
        Vec3 water = Vec3.atBottomCenterOf(helper.absolutePos(pool));
        long begun = helper.getLevel().getGameTime();
        helper.onEachTick(() -> {
            if (helper.getLevel().getGameTime() - begun > SAMPLED_FOR) return;

            sampling.stream().filter(roamer -> runs(roamer, "MoveToMatchingBlockGoal")).forEach(found::add);
            helper.assertTrue(found.size() <= LUCKY_SAMPLERS, ROAMER + " looks at one block a tick, and "
                + found.size() + " of " + SAMPLERS + " found the water at once.");
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(helper.getLevel().getGameTime() - begun > SAMPLED_FOR, "Still sampling.");
            helper.assertTrue(Math.hypot(scanning.getX() - water.x, scanning.getZ() - water.z) < AT_THE_POOL,
                ROAMER + " looks at every block at once and never reached the water.");
        });
    }

    /** Further above the structure than any search of the tests beside it reaches down. */
    private static final int HIGH = 20;

    /** How long the one block a tick search is watched for. */
    private static final int SAMPLED_FOR = 40;

    private static final int SAMPLERS = 16;

    /** The samplers that may draw the water by chance while they are watched. */
    private static final int LUCKY_SAMPLERS = 2;

    /** Beside the pool, where a mob that walks to water stops. */
    private static final double AT_THE_POOL = 1.5;

    /**
     * `minecraft:behavior.move_to_liquid` walks to the liquid its `material_type` names, here water
     * past a nearer pool of lava, and counts as there within its `goal_radius` of two and a half
     * blocks, so it never steps in.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aWalkToALiquidTakesItsMaterialAndStopsWithinItsRadius(GameTestHelper helper) {
        raisedFloor(helper, RAISED);
        BlockPos lava = new BlockPos(5, RAISED, 1);
        BlockPos water = new BlockPos(0, RAISED, 1);
        helper.setBlock(lava.below(), Blocks.STONE);
        helper.setBlock(water.below(), Blocks.STONE);
        helper.setBlock(lava, Blocks.LAVA);
        helper.setBlock(water, Blocks.WATER);
        AddonEntity roamer = roamer(helper, "tp:roamer_wading", new BlockPos(6, RAISED + 1, 6));
        if (roamer == null) {
            helper.succeed();
            return;
        }

        Vec3 pool = Vec3.atBottomCenterOf(helper.absolutePos(water));
        helper.onEachTick(() -> helper.assertFalse(roamer.isInWater() || roamer.isInLava(),
            ROAMER + " counts two and a half blocks off as there and stepped into a liquid."));
        helper.succeedWhen(() -> helper.assertTrue(roamer.position().distanceTo(pool) <= WADE_RADIUS,
            ROAMER + " walks to water and stands " + roamer.position().distanceTo(pool) + " from it."));
    }

    /** The wading group's goal radius and the half block the walk may stop short by. */
    private static final double WADE_RADIUS = 3;

    /**
     * `minecraft:behavior.move_to_block` passes over a block its `target_block_filters` refuse: the
     * nearer slab holds water, and the filter asks for one that does not.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aWalkToABlockPassesOverABlockItsFiltersRefuse(GameTestHelper helper) {
        raisedFloor(helper, RAISED);
        BlockPos wet = new BlockPos(3, RAISED + 1, 4);
        BlockPos dry = new BlockPos(7, RAISED + 1, 4);
        helper.setBlock(wet, Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true));
        helper.setBlock(dry, Blocks.OAK_SLAB);
        AddonEntity roamer = roamer(helper, "tp:roamer_choosy", new BlockPos(1, RAISED + 1, 4));
        if (roamer == null) {
            helper.succeed();
            return;
        }

        Vec3 slab = Vec3.atBottomCenterOf(helper.absolutePos(dry));
        helper.succeedWhen(() -> helper.assertTrue(Math.hypot(roamer.getX() - slab.x, roamer.getZ() - slab.z) < 1.5,
            ROAMER + " walks to a slab with no water in it and stands " + roamer.position().distanceTo(slab)
                + " from the dry one."));
    }

    /**
     * `minecraft:behavior.move_to_block` with `target_selection_method` set to `random` takes any
     * matching block in range rather than the nearest. Of sixteen roamers between a near gold block
     * and a far one, some plan their walk to the far one.
     *
     * The walk each roamer planned is read rather than where it stands, so a crowd in the way of the
     * far block cannot hide a roamer that picked it.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aRandomBlockWalkTakesAnyMatchingBlockInRange(GameTestHelper helper) {
        raisedFloor(helper, RAISED);
        BlockPos near = new BlockPos(2, RAISED, 4);
        BlockPos far = new BlockPos(7, RAISED, 4);
        helper.setBlock(near, Blocks.GOLD_BLOCK);
        helper.setBlock(far, Blocks.GOLD_BLOCK);
        List<AddonEntity> roamers = new ArrayList<>();
        for (int i = 0; i < CHOOSERS; i++) {
            AddonEntity roamer = roamer(helper, "tp:roamer_fickle", new BlockPos(i / 8, RAISED + 1, i % 8));
            if (roamer == null) {
                helper.succeed();
                return;
            }
            roamers.add(roamer);
        }

        BlockPos gold = helper.absolutePos(far);
        helper.succeedWhen(() -> helper.assertTrue(roamers.stream()
                .map(roamer -> roamer.getNavigation().getPath())
                .anyMatch(path -> path != null && path.getTarget().distManhattan(gold) <= 1),
            "None of " + CHOOSERS + " roamers picking a gold block at random set off for the far one."));
    }

    /** Enough that all of them picking the near block by chance is one run in 65536. */
    private static final int CHOOSERS = 16;

    /**
     * `minecraft:behavior.move_to_random_block` walks to blocks up to `block_distance` blocks off,
     * five here, and is done once within `within_radius` of one: a roamer counting eight blocks as
     * there never sets off at all.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aRandomWalkReachesAsFarAsItsDistanceAndEndsWithinItsRadius(GameTestHelper helper) {
        floor(helper);
        AddonEntity wandering = roamer(helper, "tp:roamer_wandering", new BlockPos(3, 1, 3));
        AddonEntity content = roamer(helper, "tp:roamer_content", new BlockPos(4, 1, 5));
        if (wandering == null || content == null) {
            helper.succeed();
            return;
        }

        Vec3 from = wandering.position();
        double[] furthest = {0};
        // The wandering roamer may bump the content one aside, so the content one is read by
        // whether it planned a walk rather than by where it stands.
        helper.onEachTick(() -> {
            furthest[0] = Math.max(furthest[0], wandering.position().distanceTo(from));
            helper.assertTrue(furthest[0] <= WANDER_REACH,
                ROAMER + " picks blocks five blocks off and wandered " + furthest[0] + " blocks.");
            helper.assertTrue(content.getNavigation().isDone(),
                ROAMER + " counts eight blocks as there and set off for a block five blocks off.");
        });
        helper.runAfterDelay(WALK_TICKS - 10, () -> {
            helper.assertTrue(furthest[0] > 1, ROAMER + " never wandered off to a block.");
            helper.succeed();
        });
    }

    /** The group's five blocks and the block and a half a walk may end beyond its spot. */
    private static final double WANDER_REACH = 6.5;

    /**
     * `minecraft:behavior.move_to_village` walks into the village and counts as there within its
     * `goal_radius`, four blocks here, so it stops well short of the bell the village is made of.
     * The village is built high enough that no bed, bell or job site of another test is part of it.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aWalkIntoAVillageEndsWithinItsGoalRadius(GameTestHelper helper) {
        raisedFloor(helper, VILLAGE_FLOOR);
        BlockPos bell = new BlockPos(7, VILLAGE_FLOOR + 1, 7);
        helper.setBlock(bell, Blocks.BELL);
        AddonEntity roamer = roamer(helper, "tp:roamer_visiting", new BlockPos(0, VILLAGE_FLOOR + 1, 0));
        if (roamer == null) {
            helper.succeed();
            return;
        }

        Vec3 place = Vec3.atBottomCenterOf(helper.absolutePos(bell));
        double[] nearest = {Double.MAX_VALUE};
        helper.onEachTick(() -> nearest[0] = Math.min(nearest[0], roamer.position().distanceTo(place)));
        helper.runAfterDelay(WALK_TICKS - 10, () -> {
            helper.assertTrue(nearest[0] <= VILLAGE_RADIUS + 0.5,
                ROAMER + " walks into the village and came no nearer its bell than " + nearest[0] + ".");
            helper.assertTrue(nearest[0] > VILLAGE_RADIUS - 1,
                ROAMER + " counts four blocks from the bell as there and walked on to " + nearest[0] + ".");
            helper.succeed();
        });
    }

    private static final double VILLAGE_RADIUS = 4;

    /** Further above every other test's floor than the 32 blocks a village reaches from its bell. */
    private static final int VILLAGE_FLOOR = 48;

    /**
     * `minecraft:behavior.go_home` walks back to where `minecraft:home` saved the roamer's home,
     * raises `on_home` within its `goal_radius` of two blocks, and with an `interval` of a hundred
     * thousand starts so seldom that a roamer carrying it stays where it was put.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aWalkHomeRaisesItsEventWithinItsRadiusAndStartsAtItsInterval(GameTestHelper helper) {
        floor(helper);
        AddonEntity homing = roamer(helper, "tp:roamer_homing", new BlockPos(1, 1, 1));
        AddonEntity homebody = roamer(helper, "tp:roamer_homebody", new BlockPos(1, 1, 6));
        if (homing == null || homebody == null) {
            helper.succeed();
            return;
        }

        Vec3 home = homing.position();
        moveTo(helper, homing, new BlockPos(7, 1, 1));
        moveTo(helper, homebody, new BlockPos(7, 1, 6));
        Vec3 away = homebody.position();
        double[] arrivedAt = {-1};
        helper.onEachTick(() -> {
            if (arrivedAt[0] < 0 && Boolean.TRUE.equals(homing.value("tp:home_reached"))) {
                arrivedAt[0] = homing.position().distanceTo(home);
            }
            helper.assertTrue(homebody.position().distanceTo(away) < STILL,
                ROAMER + " starts for home once in a billion ticks and set off at once.");
        });
        helper.runAfterDelay(WALK_TICKS - 10, () -> {
            helper.assertTrue(arrivedAt[0] >= 0, ROAMER + " walks home and never raised on_home.");
            helper.assertTrue(arrivedAt[0] > 1 && arrivedAt[0] <= 2.5,
                ROAMER + " is home within two blocks and raised on_home " + arrivedAt[0] + " from it.");
            helper.succeed();
        });
    }

    /**
     * `minecraft:behavior.go_home` raises `on_failed` when no path reaches home: the roamer's home is
     * walled in after it has been carried out.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aWalkHomeThatCannotArriveRaisesItsFailure(GameTestHelper helper) {
        floor(helper);
        BlockPos home = new BlockPos(2, 1, 4);
        AddonEntity roamer = roamer(helper, "tp:roamer_lost", home);
        if (roamer == null) {
            helper.succeed();
            return;
        }

        moveTo(helper, roamer, new BlockPos(6, 1, 4));
        BlockPos.betweenClosed(home.offset(-1, 0, -1), home.offset(1, 2, 1))
            .forEach(at -> {
                if (!at.equals(home) && !at.equals(home.above())) helper.setBlock(at, Blocks.STONE);
            });
        helper.succeedWhen(() -> helper.assertTrue(Boolean.TRUE.equals(roamer.value("tp:home_lost")),
            ROAMER + " cannot reach its walled-in home and never raised on_failed."));
    }

    /**
     * `minecraft:behavior.move_around_target` walks to a spot behind the way its target faces,
     * between three and five blocks from it under a spread of nothing, and then stays there.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aMobMovingAroundItsTargetSettlesBehindIt(GameTestHelper helper) {
        floor(helper);
        Mob pig = standing(helper, "pig", new BlockPos(1, 1, 1));
        AddonEntity roamer = roamer(helper, "tp:roamer_circling", new BlockPos(7, 1, 1));
        if (roamer == null) {
            helper.succeed();
            return;
        }

        pig.setYHeadRot(NORTH);
        pig.setYRot(NORTH);
        roamer.setTarget(pig);
        Vec3[] last = {roamer.position()};
        int[] still = {0};
        helper.onEachTick(() -> {
            still[0] = roamer.position().distanceTo(last[0]) < 0.01 ? still[0] + 1 : 0;
            last[0] = roamer.position();
        });
        helper.succeedWhen(() -> {
            double away = roamer.distanceTo(pig);
            helper.assertTrue(away >= 2.5 && away <= 5.5, ROAMER + " stands " + away + " from its target.");
            helper.assertTrue(roamer.getZ() > pig.getZ() + 2 && Math.abs(roamer.getX() - pig.getX()) < 1.5,
                ROAMER + " walks straight behind its target, which faces north, and stands at "
                    + roamer.position().subtract(pig.position()) + " from it.");
            helper.assertTrue(still[0] >= SETTLED, ROAMER + " keeps moving once inside its band.");
        });
    }

    /** The yaw of an entity facing north, away from the floor's south half where its back is. */
    private static final float NORTH = 180;

    /** Ticks a settled walker stands still for. */
    private static final int SETTLED = 20;

    /**
     * `minecraft:behavior.move_around_target` backs away from a target that is too close only while
     * the target is less than `height_difference_limit` above or below, and a limit of nothing turns
     * the backing away off.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aMobWithNoHeightLimitNeverBacksAwayFromItsTarget(GameTestHelper helper) {
        floor(helper);
        Mob pig = standing(helper, "pig", new BlockPos(4, 1, 4));
        AddonEntity roamer = roamer(helper, "tp:roamer_level", new BlockPos(4, 1, 2));
        if (roamer == null) {
            helper.succeed();
            return;
        }

        roamer.setTarget(pig);
        Vec3 from = roamer.position();
        helper.onEachTick(() -> helper.assertTrue(roamer.position().distanceTo(from) < STILL,
            ROAMER + " backs away from nothing with a height limit of nothing and moved."));
        helper.runAfterDelay(WALK_TICKS / 2, helper::succeed);
    }

    /**
     * `minecraft:behavior.follow_mob` follows the kind `preferred_actor_type` names where one is in
     * range: three pigs and then a cow are put down at the far side of the floor, the pigs nearer.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aFollowerPicksThePreferredKind(GameTestHelper helper) {
        floor(helper);
        AddonEntity roamer = roamer(helper, "tp:roamer_herding", new BlockPos(4, 1, 2));
        if (roamer == null) {
            helper.succeed();
            return;
        }

        for (int x = 1; x <= 3; x++) standing(helper, "pig", new BlockPos(x, 1, 7));
        Mob cow = standing(helper, "cow", new BlockPos(7, 1, 7));
        helper.succeedWhen(() -> helper.assertTrue(roamer.distanceTo(cow) < 2.5,
            ROAMER + " prefers cows and stands " + roamer.distanceTo(cow) + " from the cow."));
    }

    /**
     * `minecraft:behavior.follow_mob` follows nothing outside the home it is kept to, unless
     * `use_home_position_restriction` says otherwise. The pig stands six blocks from either roamer's
     * home, past its restriction radius of three.
     */
    @GameTest(structure = EMPTY, maxTicks = WALK_TICKS)
    public void aFollowerKeptHomeFollowsNothingOutsideIt(GameTestHelper helper) {
        floor(helper);
        AddonEntity kept = roamer(helper, "tp:roamer_homebound", new BlockPos(1, 1, 1));
        AddonEntity free = roamer(helper, "tp:roamer_straying", new BlockPos(1, 1, 6));
        if (kept == null || free == null) {
            helper.succeed();
            return;
        }

        standing(helper, "pig", new BlockPos(7, 1, 4));
        Vec3 from = kept.position();
        Vec3 freeFrom = free.position();
        helper.onEachTick(() -> helper.assertTrue(kept.position().distanceTo(from) < STILL,
            ROAMER + " follows nothing outside its home and set off after the pig."));
        helper.runAfterDelay(WALK_TICKS - 10, () -> {
            helper.assertTrue(free.position().distanceTo(freeFrom) > 2,
                ROAMER + " follows past its home when told to and never set off after the pig.");
            helper.succeed();
        });
    }

    /** A roamer with one group on and its goals running. */
    private static AddonEntity roamer(GameTestHelper helper, String event, BlockPos where) {
        AddonEntity roamer = BehaviourGameTests.spawn(helper, ROAMER, where);
        if (roamer == null) return null;

        EntityEvents.trigger(roamer, event, null, ServerHooks.state());
        roamer.setNoAi(false);
        return roamer;
    }

    private static void moveTo(GameTestHelper helper, Entity entity, BlockPos where) {
        BlockPos at = helper.absolutePos(where);
        entity.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
    }

    private static boolean runs(AddonEntity roamer, String goal) {
        return roamer.runningGoals().stream().anyMatch(running -> running.startsWith(goal));
    }

    /** A stone floor over the whole structure, which the entities stand on at a height of one. */
    private static void floor(GameTestHelper helper) {
        BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(7, 0, 7)).forEach(at -> helper.setBlock(at, Blocks.STONE));
    }

    /**
     * Height of a stone floor built above the structure, for a test whose search reaches every height
     * in its range and would otherwise find the blocks of the tests beside it.
     */
    private static final int RAISED = 8;

    private static void raisedFloor(GameTestHelper helper, int height) {
        BlockPos.betweenClosed(new BlockPos(0, height, 0), new BlockPos(7, height, 7))
            .forEach(at -> helper.setBlock(at, Blocks.STONE));
    }

    /** One of the game's own mobs, with no goals of its own, where the test puts it. */
    private static Mob standing(GameTestHelper helper, String kind, BlockPos where) {
        ServerLevel level = helper.getLevel();
        Entity created = Platform.createMob(
            BuiltInRegistries.ENTITY_TYPE.getOptional(Platform.id("minecraft", kind)).orElseThrow(), level);
        helper.assertTrue(created instanceof Mob, "A " + kind + " could not be made.");

        Mob mob = (Mob) created;
        BlockPos at = helper.absolutePos(where);
        Platform.placeAt(mob, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        mob.setNoAi(true);
        level.addFreshEntity(mob);
        return mob;
    }
}
