package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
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
                DIVER + " should swim up at " + speed + " and swims at "
                    + diver.getMoveControl().getSpeedModifier() + ".");
        });
    }

    /**
     * The well's own surface is three blocks above the basin round it, so a `y_dist` of four finds
     * the basin to come down in and the leap carries the diver out of the well. Where it comes down
     * is left to the jump: now and then it lands on the slabs round the well rather than in the water.
     */
    @GameTest(structure = EMPTY, maxTicks = BREACH_TICKS + 20)
    public void aBreachComesDownWithinItsYDist(GameTestHelper helper) {
        AddonEntity diver = breaching(helper, "breaching");
        if (diver == null) {
            helper.succeed();
            return;
        }

        BlockPos well = helper.absolutePos(WELL);
        helper.succeedWhen(() -> {
            double across = Math.hypot(diver.getX() - well.getX() - 0.5, diver.getZ() - well.getZ() - 0.5);
            helper.assertTrue(across > OUT_OF_THE_WELL,
                DIVER + " never leapt out of the well and stands " + across + " from its middle.");
        });
    }

    /** Further from the well's middle than a diver inside the one block of water can stand. */
    private static final double OUT_OF_THE_WELL = 0.8;

    private static final BlockPos WELL = new BlockPos(4, 1, 4);

    /** A `y_dist` of one finds only the well's own surface, so every leap goes straight up. */
    @GameTest(structure = EMPTY, maxTicks = BREACH_TICKS + 20)
    public void aBreachLooksNoFurtherUpOrDownThanItsYDist(GameTestHelper helper) {
        AddonEntity diver = breaching(helper, "breaching_level");
        if (diver == null) {
            helper.succeed();
            return;
        }

        List<Double> leaps = new ArrayList<>();
        boolean[] rising = {false};
        helper.onEachTick(() -> {
            boolean risingNow = diver.getDeltaMovement().y > LEAPING;
            if (risingNow && !rising[0]) leaps.add(diver.getDeltaMovement().horizontalDistance());
            rising[0] = risingNow;
        });
        helper.runAfterDelay(BREACH_TICKS, () -> {
            helper.assertFalse(leaps.isEmpty(), DIVER + " never leapt.");
            leaps.forEach(across -> helper.assertTrue(across < STRAIGHT_UP,
                DIVER + " leaps only within its y_dist and leapt across at " + across + "."));
            helper.succeed();
        });
    }

    /**
     * With a `y_dist` of one only the well's own column is a landing, one of 81 the ten tries of a
     * look pick from, so a look finds it about one time in eight and the goal looks every second
     * tick while the diver is in water. A hundred ticks left about one run in 300 with no leap.
     */
    private static final int BREACH_TICKS = 300;

    private static final double STRAIGHT_UP = 0.05;

    /** Rising faster than water lets anything rise on its own is a leap. */
    private static final double LEAPING = 0.3;

    /**
     * A diver in a well of one block of water whose surface stands three blocks over a basin round
     * it. The well is held in by bottom slabs, whose tops lie under the water's, so a leap rising out
     * of it clears them rather than catching on a wall the diver stands against.
     */
    private static AddonEntity breaching(GameTestHelper helper, String group) {
        BlockPos.betweenClosed(new BlockPos(-1, -3, -1), new BlockPos(POOL + 1, -2, POOL + 1))
            .forEach(at -> helper.setBlock(at, Blocks.STONE));
        BlockPos.betweenClosed(new BlockPos(0, -2, 0), new BlockPos(POOL, -2, POOL))
            .forEach(at -> helper.setBlock(at, Blocks.WATER));
        BlockPos.betweenClosed(new BlockPos(-1, -1, -1), new BlockPos(POOL + 1, 0, POOL + 1))
            .forEach(at -> helper.setBlock(at, Blocks.AIR));
        BlockPos.betweenClosed(WELL.offset(-1, -3, -1), WELL.offset(1, -1, 1))
            .forEach(at -> helper.setBlock(at, Blocks.STONE));
        BlockPos.betweenClosed(WELL.offset(-1, 0, -1), WELL.offset(1, 0, 1))
            .forEach(at -> helper.setBlock(at, Blocks.SMOOTH_STONE_SLAB));
        helper.setBlock(WELL, Blocks.WATER);
        return diver(helper, group, WELL);
    }

    /**
     * `leader_filters` names who leads: the pig carrying the tag, past an untagged one nearer by,
     * though neither is the diver's own kind.
     */
    @GameTest(structure = EMPTY, maxTicks = FOLLOW_TICKS)
    public void aFollowerTakesTheLeaderItsFiltersName(GameTestHelper helper) {
        pig(helper, new BlockPos(4, 0, 1), false);
        Mob leader = pig(helper, new BlockPos(7, 0, 4), true);
        AddonEntity diver = diver(helper, "following", new BlockPos(1, 0, 4));
        if (diver == null) {
            helper.succeed();
            return;
        }

        helper.succeedWhen(() -> helper.assertTrue(diver.distanceTo(leader) < CAUGHT_UP,
            DIVER + " follows the tagged pig and is " + diver.distanceTo(leader) + " from it."));
    }

    /**
     * A leader turns up after both divers' first search found nobody. The one that always looks
     * searches again after its `search_cooldown` of three seconds; the other never searches again.
     * The floor stands high, so neither reaches the tagged pig of the test beside it.
     */
    @GameTest(structure = EMPTY, maxTicks = FOLLOW_TICKS)
    public void aFollowerSearchesAgainOnlyWhenToldToAndAfterItsCooldown(GameTestHelper helper) {
        BlockPos.betweenClosed(new BlockPos(0, HIGH - 1, 0), new BlockPos(POOL, HIGH - 1, POOL))
            .forEach(at -> helper.setBlock(at, Blocks.STONE));
        AddonEntity seeking = diver(helper, "following", new BlockPos(1, HIGH, 2));
        AddonEntity giving = diver(helper, "following_once", new BlockPos(1, HIGH, 6));
        if (seeking == null) {
            helper.succeed();
            return;
        }

        long[] followedAt = {-1};
        helper.onEachTick(() -> {
            if (followedAt[0] < 0 && following(seeking)) followedAt[0] = helper.getTick();
            helper.assertFalse(following(giving), DIVER + " searched again without always_look_for_leader.");
        });
        helper.runAfterDelay(LEADER_ARRIVES, () -> pig(helper, new BlockPos(5, HIGH, 4), true));
        helper.runAfterDelay(FOLLOW_TICKS - 10, () -> {
            helper.assertTrue(followedAt[0] >= SEARCH_COOLDOWN,
                DIVER + " searches again after sixty ticks and followed at tick " + followedAt[0] + ".");
            helper.succeed();
        });
    }

    /**
     * `within_radius` of 4 is how far the leader may be: a tagged pig six blocks off is never
     * followed, though the unstated reach of twelve would follow it. `follow_distance` of 1.5 is
     * where the walk ends, nearer than the default three, for a pig three blocks off.
     */
    @GameTest(structure = EMPTY, maxTicks = FOLLOW_TICKS)
    public void aFollowerKeepsToItsStatedReachAndDistance(GameTestHelper helper) {
        BlockPos.betweenClosed(new BlockPos(0, HIGH - 1, 0), new BlockPos(POOL, HIGH - 1, POOL))
            .forEach(at -> helper.setBlock(at, Blocks.STONE));
        pig(helper, new BlockPos(7, HIGH, 2), true);
        Mob leader = pig(helper, new BlockPos(4, HIGH, 7), true);
        AddonEntity far = diver(helper, "following_bounded", new BlockPos(1, HIGH, 2));
        AddonEntity near = diver(helper, "following_bounded", new BlockPos(1, HIGH, 7));
        if (far == null) {
            helper.succeed();
            return;
        }

        helper.onEachTick(() -> helper.assertFalse(following(far),
            DIVER + " followed a leader past its within_radius."));
        helper.runAfterDelay(FOLLOW_TICKS - 10, () -> {
            double gap = near.distanceTo(leader);
            helper.assertTrue(gap < STOPPED_SHORT,
                DIVER + " stops at its follow_distance and was " + gap + " from the leader.");
            helper.succeed();
        });
    }

    private static final double STOPPED_SHORT = 2.4;

    private static final int FOLLOW_TICKS = 140;

    private static final int LEADER_ARRIVES = 10;

    private static final int SEARCH_COOLDOWN = 60;

    private static final double CAUGHT_UP = 3.5;

    /** High enough that the follow tests' twelve block searches never reach each other. */
    private static final int HIGH = 30;

    private static boolean following(AddonEntity diver) {
        return diver.runningGoals().stream().anyMatch(goal -> goal.contains("FollowKinGoal"));
    }

    /** A pig standing still, carrying the tag the divers' `leader_filters` ask for where asked. */
    private static Mob pig(GameTestHelper helper, BlockPos where, boolean leads) {
        Mob pig = (Mob) Platform.createMob(BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", "pig")).orElseThrow(), helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        Platform.placeAt(pig, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        pig.setNoAi(true);
        if (leads) pig.addTag("tp_diver_leader");
        helper.getLevel().addFreshEntity(pig);
        return pig;
    }

    /** A named diver does not dig unless `allow_dig_when_named` says it may. */
    @GameTest(structure = EMPTY, maxTicks = DIG_TICKS + 20)
    public void aNamedDiverDigsOnlyWhenAllowed(GameTestHelper helper) {
        AddonEntity refused = diver(helper, "digging_named", new BlockPos(2, 0, 2));
        AddonEntity allowed = diver(helper, "digging_named_allowed", new BlockPos(2, 0, 6));
        if (refused == null) {
            helper.succeed();
            return;
        }

        refused.setCustomName(Component.literal("Named"));
        allowed.setCustomName(Component.literal("Named"));
        helper.runAfterDelay(DIG_TICKS, () -> {
            helper.assertTrue(allowed.getPose() == Pose.DIGGING, DIVER + " allowed to dig when named never dug.");
            helper.assertTrue(refused.getPose() != Pose.DIGGING, DIVER + " dug while named.");
            helper.succeed();
        });
    }

    /**
     * With `digs_in_daylight` a diver under the open sky by day digs at once, though its idle time
     * of a minute has not gone by; one without it waits.
     */
    @GameTest(structure = EMPTY, maxTicks = DIG_TICKS + 20, environment = DAYTIME)
    public void aDiverDigsAtOnceInDaylight(GameTestHelper helper) {
        AddonEntity sunlit = diver(helper, "digging_sunlit", new BlockPos(2, 0, 2));
        AddonEntity patient = diver(helper, "digging_patient", new BlockPos(2, 0, 6));
        if (sunlit == null) {
            helper.succeed();
            return;
        }

        helper.runAfterDelay(DIG_TICKS, () -> {
            helper.assertTrue(helper.getLevel().canSeeSky(sunlit.blockPosition()), DIVER + " stands under a roof.");
            helper.assertTrue(sunlit.getPose() == Pose.DIGGING, DIVER + " never dug in daylight.");
            helper.assertTrue(patient.getPose() != Pose.DIGGING, DIVER + " dug before its idle time was up.");
            helper.succeed();
        });
    }

    private static final int DIG_TICKS = 20;

    /** A test environment of morning, the mod's own. */
    private static final String DAYTIME = "mcaddon:gametest/daytime";

    /**
     * A diver of the `guardian_elder` family beams `elder_extra_magic_damage`, four, harder than one
     * without it, at the same difficulty.
     */
    @GameTest(structure = EMPTY, maxTicks = BEAM_TICKS)
    public void anElderBeamsHarderByItsElderExtraDamage(GameTestHelper helper) {
        float[] plain = beamed(helper, "beaming", 1, 5);
        float[] elder = beamed(helper, "beaming_elder", 6, 5);
        helper.succeedWhen(() -> {
            helper.assertTrue(plain[0] > 0 && elder[0] > 0, DIVER + " has not beamed both pigs yet.");
            helper.assertTrue(Math.abs(elder[0] - plain[0] - ELDER_EXTRA) < 0.01,
                DIVER + " as an elder beams " + ELDER_EXTRA + " harder and took " + elder[0] + " against "
                    + plain[0] + ".");
        });
    }

    /** `min_distance` does not hold for an elder, which beams a pig two blocks off. */
    @GameTest(structure = EMPTY, maxTicks = BEAM_TICKS)
    public void anElderBeamsInsideItsMinDistance(GameTestHelper helper) {
        float[] plain = beamed(helper, "beaming", 1, 2);
        float[] elder = beamed(helper, "beaming_elder", 6, 2);
        helper.runAfterDelay(BEAM_TICKS - 10, () -> {
            helper.assertTrue(elder[0] > 0, DIVER + " as an elder never beamed the pig inside min_distance.");
            helper.assertTrue(plain[0] == 0, DIVER + " beamed a pig inside its min_distance.");
            helper.succeed();
        });
    }

    private static final int BEAM_TICKS = 60;

    private static final float ELDER_EXTRA = 4;

    /**
     * What the first beam of a diver in the group took off a pig `away` blocks east of it, on the
     * row `row`, or nothing while it has not beamed.
     */
    private static float[] beamed(GameTestHelper helper, String group, int row, int away) {
        float[] took = {0};
        Mob pig = pig(helper, new BlockPos(1 + away, 0, row), false);
        AddonEntity diver = diver(helper, group, new BlockPos(1, 0, row));
        if (diver == null) {
            helper.succeed();
            return took;
        }

        diver.setTarget(pig);
        helper.onEachTick(() -> {
            if (took[0] == 0) took[0] = pig.getMaxHealth() - pig.getHealth();
        });
        return took;
    }

    /**
     * On the ground a diver breathes its `ground_flame_count` of two times and no more, and each
     * breath leaves a cloud of `smoke_radius` three, `smoke_time` four seconds and `smoke_color` green.
     * Its group states no `flame_time`, so both breaths of the default half second are over well
     * inside two seconds.
     */
    @GameTest(structure = EMPTY, maxTicks = FLAME_TICKS + 20)
    public void aDiverBreathesItsGroundFlameCountAndLeavesItsSmoke(GameTestHelper helper) {
        Mob pig = pig(helper, new BlockPos(5, 0, 4), false);
        // An invulnerable pig is no target at all, so this one only lasts through the flames.
        pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(TOUGH);
        pig.setHealth(TOUGH);
        AddonEntity diver = diver(helper, "flaming", new BlockPos(2, 0, 4));
        if (diver == null) {
            helper.succeed();
            return;
        }

        int[] roars = {0};
        boolean[] roaring = {false};
        helper.onEachTick(() -> {
            boolean roaringNow = diver.getPose() == Pose.ROARING;
            if (roaringNow && !roaring[0]) roars[0]++;
            roaring[0] = roaringNow;
        });
        // Once it stands on the floor, so every breath is one on the ground.
        helper.runAfterDelay(SETTLED, () -> diver.setTarget(pig));
        helper.runAfterDelay(SMOKE_CHECK, () -> {
            helper.assertTrue(roars[0] == GROUND_FLAMES,
                DIVER + " breathes twice in two seconds and breathed " + roars[0] + " times.");
            List<AreaEffectCloud> clouds = helper.getLevel().getEntitiesOfClass(AreaEffectCloud.class,
                diver.getBoundingBox().inflate(SMOKE_SEARCH), cloud -> cloud.getOwner() == diver);
            helper.assertFalse(clouds.isEmpty(), DIVER + " left no smoke.");
            clouds.forEach(cloud -> {
                helper.assertTrue(cloud.getRadius() == SMOKE_RADIUS,
                    DIVER + " leaves smoke three blocks wide and left " + cloud.getRadius() + ".");
                helper.assertTrue(cloud.getDuration() == SMOKE_TICKS,
                    DIVER + " leaves smoke for four seconds and left it for " + cloud.getDuration() + " ticks.");
                helper.assertTrue(cloud.getParticle() instanceof ColorParticleOption tinted
                        && tinted.getRed() == 0 && tinted.getGreen() == 1 && tinted.getBlue() == 0,
                    DIVER + " leaves green smoke and left " + cloud.getParticle() + ".");
            });
        });
        helper.runAfterDelay(FLAME_TICKS, () -> {
            helper.assertTrue(roars[0] == GROUND_FLAMES,
                DIVER + " breathes twice on the ground and breathed " + roars[0] + " times.");
            helper.succeed();
        });
    }

    private static final int FLAME_TICKS = 120;

    private static final int SETTLED = 5;

    private static final int SMOKE_CHECK = 40;

    private static final double SMOKE_SEARCH = 6;

    private static final float SMOKE_RADIUS = 3;

    private static final int SMOKE_TICKS = 80;

    private static final int GROUND_FLAMES = 2;

    private static final float TOUGH = 1000;

    /**
     * `minecraft:behavior.player_ride_tamed` holds the move control its `control_flags` name while
     * the owner rides, so the stroll after it, which runs while nobody rides, waits.
     */
    @GameTest(structure = EMPTY, maxTicks = RIDE_TICKS * 2 + 20)
    public void aRiddenDiverHoldsTheControlsItsRideNames(GameTestHelper helper) {
        AddonEntity diver = diver(helper, "ridden", new BlockPos(4, 0, 4));
        if (diver == null) {
            helper.succeed();
            return;
        }

        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        diver.setOwner(owner);
        // Java's strolls stop setting off once a mob has gone five seconds with no player near.
        helper.onEachTick(() -> diver.setNoActionTime(0));
        long[] mountedAt = {-1};
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(strolling(diver), DIVER + " never strolled unridden."))
            .thenExecute(() -> {
                helper.assertTrue(owner.startRiding(diver), DIVER + " would not carry its owner.");
                mountedAt[0] = helper.getTick();
            })
            .thenIdle(RIDE_TICKS)
            .thenExecute(() -> {
                helper.assertTrue(owner.getVehicle() == diver, DIVER + " lost its rider.");
                helper.assertFalse(strolling(diver), DIVER + " strolls while its owner rides.");
            })
            .thenSucceed();
        // The selector looks at its goals every second tick, so the stroll stops within a few.
        helper.onEachTick(() -> {
            if (mountedAt[0] >= 0 && helper.getTick() > mountedAt[0] + SELECTOR_SLACK) {
                helper.assertFalse(strolling(diver), DIVER + " strolls while its owner rides.");
            }
        });
    }

    private static final int SELECTOR_SLACK = 4;

    private static final int RIDE_TICKS = 40;

    private static boolean strolling(AddonEntity diver) {
        return diver.runningGoals().stream().anyMatch(goal -> goal.contains("Stroll"));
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
