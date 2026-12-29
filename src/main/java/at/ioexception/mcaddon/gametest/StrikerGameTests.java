package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.server.EntityEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * The fields the Bedrock melee goals share, which `tp:striker` carries one group each of, read back
 * off the world.
 */
public final class StrikerGameTests {
    private static final String STRIKER = "tp:striker";

    /**
     * A chase plans a new path no sooner than its path times allow, and later past either boundary.
     * Each striker plans once as it sets off; the pig is then moved, and only the striker whose wait
     * is a tick or two has planned towards where it went.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 80)
    public void aChasePlansItsPathAsOftenAsItsPathTimesSay(GameTestHelper helper) {
        floor(helper);
        AddonEntity quick = striker(helper, "tp:striker_make_quick", new BlockPos(0, 1, 0));
        if (quick == null) {
            helper.succeed();
            return;
        }
        List<AddonEntity> waiting = List.of(
            striker(helper, "tp:striker_make_slow", new BlockPos(0, 1, 2)),
            striker(helper, "tp:striker_make_inner", new BlockPos(0, 1, 4)),
            striker(helper, "tp:striker_make_outer", new BlockPos(0, 1, 6)));
        Mob pig = still(helper, "pig", new BlockPos(7, 1, 0));
        quick.setTarget(pig);
        waiting.forEach(striker -> striker.setTarget(pig));
        BlockPos first = pig.blockPosition();

        helper.runAfterDelay(30, () -> {
            waiting.forEach(striker -> helper.assertTrue(first.equals(pathedTo(striker)),
                STRIKER + " never planned its first path to the pig."));
            BlockPos moved = helper.absolutePos(new BlockPos(7, 1, 7));
            PlatformMobs.placeAt(pig, moved.getX() + 0.5, moved.getY(), moved.getZ() + 0.5, 0f, 0f);
            helper.runAfterDelay(15, () -> {
                helper.assertTrue(moved.equals(pathedTo(quick)),
                    STRIKER + " planning every tick or two has not planned to where the pig went.");
                waiting.forEach(striker -> helper.assertTrue(first.equals(pathedTo(striker)),
                    STRIKER + " waiting five seconds or more planned to where the pig went."));
                helper.succeed();
            });
        });
    }

    /**
     * A chase that found no path waits `path_fail_time_increase` longer. Both strikers float out of
     * reach of the ground, where no path is planned, until they are let down and the pig is moved away.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void aChaseThatFoundNoPathWaitsItsFailTime(GameTestHelper helper) {
        floor(helper);
        AddonEntity retrying = striker(helper, "tp:striker_make_retrying", new BlockPos(1, 3, 1));
        if (retrying == null) {
            helper.succeed();
            return;
        }
        AddonEntity failing = striker(helper, "tp:striker_make_failing", new BlockPos(3, 3, 1));
        Mob pig = still(helper, "pig", new BlockPos(2, 3, 1));
        for (Mob mob : List.of(retrying, failing, pig)) mob.setNoGravity(true);
        retrying.setTarget(pig);
        failing.setTarget(pig);

        helper.runAfterDelay(25, () -> {
            for (Mob mob : List.of(retrying, failing, pig)) mob.setNoGravity(false);
            moveTo(helper, pig, new BlockPos(2, 1, 4));
        });
        // Moved again once both have landed, since a chase plans only for a target that has moved.
        BlockPos away = helper.absolutePos(new BlockPos(2, 1, 6));
        helper.runAfterDelay(35, () -> moveTo(helper, pig, new BlockPos(2, 1, 6)));
        helper.runAfterDelay(75, () -> {
            helper.assertTrue(away.equals(pathedTo(retrying)),
                STRIKER + " waiting the default fail time never planned to the pig once it landed.");
            helper.assertFalse(away.equals(pathedTo(failing)),
                STRIKER + " waiting ten seconds after a failed plan planned to the pig within four.");
            helper.succeed();
        });
    }

    private static void moveTo(GameTestHelper helper, Mob mob, BlockPos to) {
        BlockPos at = helper.absolutePos(to);
        PlatformMobs.placeAt(mob, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
    }

    /**
     * The head turns at most `y_max_head_rotation` and `x_max_rotation` degrees a tick towards the
     * target. Both strikers float beside a pig a little above and behind them, so no walk turns them,
     * and track it, since a chase with no path ends at once unless it tracks.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 70)
    public void theHeadTurnsAsFastAsTheMeleeGoalAllows(GameTestHelper helper) {
        AddonEntity stiff = striker(helper, "tp:striker_make_stiff", new BlockPos(1, 2, 3));
        if (stiff == null) {
            helper.succeed();
            return;
        }
        AddonEntity supple = striker(helper, "tp:striker_make_supple", new BlockPos(5, 2, 3));
        Mob stiffPig = still(helper, "pig", new BlockPos(1, 2, 2));
        Mob supplePig = still(helper, "pig", new BlockPos(5, 2, 2));
        for (Mob mob : List.of(stiff, supple, stiffPig, supplePig)) mob.setNoGravity(true);
        // Raised so its box still overlaps the striker's, which puts it in reach with its eyes above.
        for (Mob pig : List.of(stiffPig, supplePig)) {
            PlatformMobs.placeAt(pig, pig.getX(), pig.getY() + RAISED, pig.getZ(), 0f, 0f);
        }
        stiff.setTarget(stiffPig);
        supple.setTarget(supplePig);

        List<AddonEntity> strikers = List.of(stiff, supple);
        long[] since = {-1, -1};
        float[] turned = new float[2];
        float[] steepest = new float[2];
        helper.onEachTick(() -> {
            for (int i = 0; i < 2; i++) {
                AddonEntity striker = strikers.get(i);
                if (since[i] < 0 && striker.runningGoals().stream().anyMatch(goal -> goal.startsWith("MeleeGoal"))) {
                    since[i] = helper.getTick();
                }
                if (since[i] < 0 || helper.getTick() - since[i] > TURNING_TICKS) continue;
                turned[i] = Math.abs(Mth.wrapDegrees(striker.getYHeadRot()));
                steepest[i] = Math.max(steepest[i], Math.abs(striker.getXRot()));
            }
        });
        helper.runAfterDelay(50, () -> {
            helper.assertTrue(turned[0] > 0 && turned[0] <= STIFF_TURN * (TURNING_TICKS + 1),
                STRIKER + " turning its head 5 degrees a tick turned it " + turned[0] + " in " + TURNING_TICKS + ".");
            helper.assertTrue(steepest[0] > 0 && steepest[0] <= STIFF_TURN + 0.01f,
                STRIKER + " tilting its head 5 degrees tilted it " + steepest[0] + ".");
            helper.assertTrue(turned[1] > STIFF_TURN * (TURNING_TICKS + 1),
                STRIKER + " turning its head 60 degrees a tick turned it " + turned[1] + " in " + TURNING_TICKS + ".");
            helper.assertTrue(steepest[1] > STIFF_TURN * 2,
                STRIKER + " tilting its head 80 degrees tilted it at most " + steepest[1] + ".");
            helper.succeed();
        });
    }

    private static final float STIFF_TURN = 5;

    /** Ticks of looking after which the stiff head is under the 75 degrees it may lead the body by. */
    private static final int TURNING_TICKS = 8;

    private static final double RAISED = 0.9;

    /** Ticks for a striker spawned on the floor to land, since a plan made in the air finds no path. */
    private static final int LANDED = 5;

    /** `attack_types` keeps a melee goal off a cow while a pig in the same reach is hit. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 80)
    public void aMeleeGoalAttacksOnlyTheTypeItNames(GameTestHelper helper) {
        floor(helper);
        AddonEntity atCow = striker(helper, "tp:striker_make_choosy", new BlockPos(1, 1, 1));
        if (atCow == null) {
            helper.succeed();
            return;
        }
        AddonEntity atPig = striker(helper, "tp:striker_make_choosy", new BlockPos(1, 1, 5));
        Mob cow = still(helper, "cow", new BlockPos(2, 1, 1));
        Mob pig = still(helper, "pig", new BlockPos(2, 1, 5));
        atCow.setTarget(cow);
        atPig.setTarget(pig);
        helper.runAfterDelay(50, () -> {
            helper.assertTrue(pig.getHealth() < pig.getMaxHealth(), STRIKER + " naming pigs never hit the pig.");
            helper.assertTrue(cow.getHealth() == cow.getMaxHealth(), STRIKER + " naming pigs hit a cow.");
            helper.succeed();
        });
    }

    /** `minecraft:behavior.delayed_attack` makes its `sound_event` as it swings. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 80)
    public void aDelayedAttackMakesItsSoundAsItSwings(GameTestHelper helper) {
        floor(helper);
        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, new BlockPos(5, 1, 5));
        AddonEntity striker = striker(helper, "tp:striker_make_swinging", new BlockPos(1, 1, 1));
        if (striker == null) {
            listener.leave();
            helper.succeed();
            return;
        }
        Mob pig = still(helper, "pig", new BlockPos(2, 1, 1));
        striker.setTarget(pig);
        helper.succeedWhen(() -> {
            helper.assertFalse(listener.heard("tp:striker.roar", striker).isEmpty(),
                STRIKER + " swung without the roar its sound_event names.");
            listener.leave();
        });
    }

    /**
     * `minecraft:behavior.use_kinetic_weapon` keeps to its `attack_types` and raises `on_kill` when
     * its blow kills.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void aKineticWeaponKeepsToItsTypeAndRaisesItsKill(GameTestHelper helper) {
        floor(helper);
        AddonEntity atCow = striker(helper, "tp:striker_make_lancing", new BlockPos(0, 1, 1));
        if (atCow == null) {
            helper.succeed();
            return;
        }
        AddonEntity atPig = striker(helper, "tp:striker_make_lancing", new BlockPos(0, 1, 5));
        Mob cow = still(helper, "cow", new BlockPos(3, 1, 1));
        Mob pig = still(helper, "pig", new BlockPos(3, 1, 5));
        pig.setHealth(0.01f);
        helper.runAfterDelay(LANDED, () -> {
            atCow.setTarget(cow);
            atPig.setTarget(pig);
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(atPig.components().has("minecraft:is_chested"),
                STRIKER + " lancing pigs never raised its on_kill event.");
            helper.assertTrue(cow.getHealth() == cow.getMaxHealth(), STRIKER + " lancing pigs hit a cow.");
        });
    }

    /**
     * `minecraft:behavior.charge_attack` starts only inside its `max_distance`, makes its
     * `sound_event` as it sets off and hits on contact. Both pigs stand three and a half blocks off.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 80)
    public void aChargeStartsInsideItsDistanceAndHitsOnContact(GameTestHelper helper) {
        floor(helper);
        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, new BlockPos(7, 1, 3));
        AddonEntity charging = striker(helper, "tp:striker_make_charging", new BlockPos(0, 1, 1));
        if (charging == null) {
            listener.leave();
            helper.succeed();
            return;
        }
        AddonEntity close = striker(helper, "tp:striker_make_charging_close", new BlockPos(0, 1, 5));
        Mob far = still(helper, "pig", new BlockPos(3, 1, 1));
        Mob near = still(helper, "pig", new BlockPos(3, 1, 5));
        for (Mob pig : List.of(far, near)) PlatformMobs.placeAt(pig, pig.getX() + 0.5, pig.getY(), pig.getZ(), 0f, 0f);
        helper.runAfterDelay(LANDED, () -> {
            charging.setTarget(far);
            close.setTarget(near);
        });
        helper.runAfterDelay(60, () -> {
            helper.assertTrue(far.getHealth() < far.getMaxHealth(),
                STRIKER + " charging within 4 never hit a pig 3.5 off.");
            AABB chargingRow = AABB.encapsulatingFullBlocks(helper.absolutePos(BlockPos.ZERO),
                helper.absolutePos(new BlockPos(7, 2, 2)));
            helper.assertFalse(listener.heard("tp:striker.charge", chargingRow).isEmpty(),
                STRIKER + " charged without the sound its sound_event names.");
            helper.assertTrue(near.getHealth() == near.getMaxHealth(),
                STRIKER + " charging only within 3 hit a pig 3.5 off.");
            listener.leave();
            helper.succeed();
        });
    }

    /**
     * `minecraft:behavior.fire_at_target` turns its head at most `max_head_rotation_y` and
     * `max_head_rotation_x` degrees a tick. The pig floats forty degrees to one side and above.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 60)
    public void aShooterTurnsItsHeadAsFastAsItsGoalAllows(GameTestHelper helper) {
        floor(helper);
        AddonEntity striker = striker(helper, "tp:striker_make_aiming", new BlockPos(1, 1, 1));
        if (striker == null) {
            helper.succeed();
            return;
        }
        Mob pig = still(helper, "pig", new BlockPos(1, 4, 1));
        pig.setNoGravity(true);
        double side = Math.toRadians(SIDEWAYS);
        PlatformMobs.placeAt(pig, striker.getX() - Math.sin(side) * AWAY, pig.getY(),
            striker.getZ() + Math.cos(side) * AWAY, 0f, 0f);
        striker.setTarget(pig);

        long[] since = {-1};
        float[] turned = new float[1];
        float[] steepest = new float[1];
        helper.onEachTick(() -> {
            if (since[0] < 0 && striker.runningGoals().stream().anyMatch(goal -> goal.startsWith("FireAtTargetGoal"))) {
                since[0] = helper.getTick();
            }
            if (since[0] < 0) return;
            if (helper.getTick() - since[0] <= SHOOTER_TICKS) {
                turned[0] = Math.abs(Mth.wrapDegrees(striker.getYHeadRot()));
            }
            steepest[0] = Math.max(steepest[0], Math.abs(striker.getXRot()));
        });
        helper.runAfterDelay(40, () -> {
            helper.assertTrue(since[0] >= 0, STRIKER + " never took aim at the pig.");
            helper.assertTrue(turned[0] > 0 && turned[0] <= STIFF_TURN * (SHOOTER_TICKS + 1),
                STRIKER + " aiming at 5 degrees a tick turned " + turned[0] + " in " + SHOOTER_TICKS + " ticks.");
            helper.assertTrue(steepest[0] > 0 && steepest[0] <= STIFF_TURN + 0.01f,
                STRIKER + " aiming at 5 degrees a tick tilted its head " + steepest[0] + ".");
            helper.succeed();
        });
    }

    /** Inside the goal's 45 degrees either way, and more than a stiff head turns in `SHOOTER_TICKS`. */
    private static final double SIDEWAYS = 40;

    private static final double AWAY = 3;

    private static final int SHOOTER_TICKS = 4;

    /**
     * `set_persistent` on the leap, the pounce, the ranged attack and the slime attack keeps the
     * entity from despawning once that goal goes after a player.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void anAttackerGoingAfterAPlayerBecomesPersistent(GameTestHelper helper) {
        floor(helper);
        AddonEntity leaping = striker(helper, "tp:striker_make_leaping", new BlockPos(1, 1, 4));
        if (leaping == null) {
            helper.succeed();
            return;
        }
        List<AddonEntity> strikers = List.of(leaping,
            striker(helper, "tp:striker_make_pouncing", new BlockPos(7, 1, 4)),
            striker(helper, "tp:striker_make_ranging", new BlockPos(4, 1, 1)),
            striker(helper, "tp:striker_make_slime_keeping", new BlockPos(4, 1, 7)));
        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, new BlockPos(4, 1, 4));
        ServerPlayer player = listener.player();
        player.setGameMode(GameType.SURVIVAL);
        strikers.forEach(striker -> helper.assertFalse(striker.isPersistenceRequired(),
            STRIKER + " was persistent before it went after anybody."));
        helper.runAfterDelay(LANDED, () -> strikers.forEach(striker -> striker.setTarget(player)));
        helper.succeedWhen(() -> {
            strikers.forEach(striker -> helper.assertTrue(striker.isPersistenceRequired(),
                STRIKER + " with " + striker.components().groups() + " went after a player and is not persistent."));
            listener.leave();
        });
    }

    /**
     * `minecraft:behavior.slime_attack` turns at most `y_max_rotation` and tilts at most
     * `x_max_rotation` degrees a tick towards a pig behind and above it.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 60)
    public void aSlimeAttackTurnsAsFastAsItAllows(GameTestHelper helper) {
        floor(helper);
        AddonEntity striker = striker(helper, "tp:striker_make_slime_stiff", new BlockPos(3, 1, 4));
        if (striker == null) {
            helper.succeed();
            return;
        }
        Mob pig = still(helper, "pig", new BlockPos(3, 3, 2));
        pig.setNoGravity(true);
        striker.setTarget(pig);
        long[] since = {-1};
        float[] turned = new float[1];
        float[] steepest = new float[1];
        helper.onEachTick(() -> {
            if (since[0] < 0 && striker.runningGoals().stream().anyMatch(goal -> goal.startsWith("SlimeGoal"))) {
                since[0] = helper.getTick();
            }
            if (since[0] < 0 || helper.getTick() - since[0] > TURNING_TICKS) return;
            turned[0] = Math.abs(Mth.wrapDegrees(striker.getYRot()));
            steepest[0] = Math.max(steepest[0], Math.abs(striker.getXRot()));
        });
        helper.runAfterDelay(40, () -> {
            helper.assertTrue(turned[0] > 0 && turned[0] <= STIFF_TURN * (TURNING_TICKS + 1),
                STRIKER + " hopping at 5 degrees a tick turned " + turned[0] + " in " + TURNING_TICKS + " ticks.");
            helper.assertTrue(steepest[0] > 0 && steepest[0] <= STIFF_TURN + 0.01f,
                STRIKER + " hopping at 5 degrees a tick tilted its head " + steepest[0] + ".");
            helper.succeed();
        });
    }

    /**
     * `ranged_fov` keeps a shooter whose head turns half a degree a tick from shooting a pig behind
     * it, where a shooter that sees all round shoots.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 80)
    public void aShooterShootsOnlyInsideItsFieldOfView(GameTestHelper helper) {
        floor(helper);
        AddonEntity narrow = striker(helper, "tp:striker_make_ranged_narrow", new BlockPos(1, 1, 3));
        if (narrow == null) {
            helper.succeed();
            return;
        }
        AddonEntity wide = striker(helper, "tp:striker_make_ranged_wide", new BlockPos(6, 1, 3));
        Mob behindNarrow = still(helper, "pig", new BlockPos(1, 1, 1));
        Mob behindWide = still(helper, "pig", new BlockPos(6, 1, 1));
        narrow.setTarget(behindNarrow);
        wide.setTarget(behindWide);
        helper.runAfterDelay(60, () -> {
            helper.assertTrue(behindWide.getHealth() < behindWide.getMaxHealth() || !behindWide.isAlive(),
                STRIKER + " seeing all round never shot the pig behind it.");
            helper.assertTrue(behindNarrow.getHealth() == behindNarrow.getMaxHealth(),
                STRIKER + " seeing ten degrees ahead shot a pig behind it.");
            helper.succeed();
        });
    }

    /**
     * Under `in_range_movement_mode` `follow_target` a shooter in range walks on towards the target,
     * where under `hold_position` it stands.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 80)
    public void aFollowingShooterWalksOnInRange(GameTestHelper helper) {
        floor(helper);
        AddonEntity following = striker(helper, "tp:striker_make_ranged_following", new BlockPos(0, 1, 1));
        if (following == null) {
            helper.succeed();
            return;
        }
        AddonEntity holding = striker(helper, "tp:striker_make_ranged_holding", new BlockPos(0, 1, 5));
        Mob ahead = still(helper, "cow", new BlockPos(6, 1, 1));
        Mob aheadHeld = still(helper, "cow", new BlockPos(6, 1, 5));
        for (AddonEntity striker : List.of(following, holding)) {
            striker.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(WALKING);
        }
        helper.runAfterDelay(LANDED, () -> {
            following.setTarget(ahead);
            holding.setTarget(aheadHeld);
        });
        helper.runAfterDelay(60, () -> {
            helper.assertTrue(following.distanceTo(ahead) < 4.5,
                STRIKER + " following its target stopped " + following.distanceTo(ahead) + " away.");
            helper.assertTrue(holding.distanceTo(aheadHeld) > 5.5,
                STRIKER + " holding its position walked to " + holding.distanceTo(aheadHeld) + " away.");
            helper.succeed();
        });
    }

    private static final double WALKING = 0.3;

    /**
     * An `aquatic_charge_attack` stating the first schema's `charge_speed_multiplier` charges at that
     * multiple of its movement speed, where one stating neither field charges at the absolute default.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 60)
    public void anAquaticChargeRunsAtItsSpeedMultiplier(GameTestHelper helper) {
        floor(helper);
        AddonEntity surging = striker(helper, "tp:striker_make_surging", new BlockPos(0, 1, 1));
        if (surging == null) {
            helper.succeed();
            return;
        }
        AddonEntity plain = striker(helper, "tp:striker_make_surging_plain", new BlockPos(0, 1, 5));
        List<AddonEntity> strikers = List.of(surging, plain);
        List<Mob> pigs = List.of(still(helper, "pig", new BlockPos(7, 1, 1)),
            still(helper, "pig", new BlockPos(7, 1, 5)));
        helper.runAfterDelay(LANDED, () -> {
            surging.setTarget(pigs.get(0));
            plain.setTarget(pigs.get(1));
        });
        double[] fastest = new double[2];
        helper.onEachTick(() -> {
            for (int i = 0; i < 2; i++) {
                AddonEntity striker = strikers.get(i);
                double moved = Math.hypot(striker.getX() - striker.xo, striker.getZ() - striker.zo);
                fastest[i] = Math.max(fastest[i], moved);
            }
        });
        helper.runAfterDelay(40, () -> {
            helper.assertTrue(fastest[0] > 0.15,
                STRIKER + " charging at twice its movement of 0.1 moved at most " + fastest[0] + " a tick.");
            helper.assertTrue(fastest[1] > 0 && fastest[1] < 0.1,
                STRIKER + " charging at the default 0.06 moved " + fastest[1] + " a tick.");
            helper.succeed();
        });
    }

    /** A young rammer knocks back by `baby_knockback_modifier` of its force. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void aYoungRammerKnocksBackByItsModifier(GameTestHelper helper) {
        floor(helper);
        AddonEntity soft = striker(helper, "tp:striker_make_butting_soft", new BlockPos(0, 1, 1));
        if (soft == null) {
            helper.succeed();
            return;
        }
        AddonEntity full = striker(helper, "tp:striker_make_butting_full", new BlockPos(0, 1, 6));
        Mob softPig = still(helper, "pig", new BlockPos(5, 1, 1));
        Mob fullPig = still(helper, "pig", new BlockPos(5, 1, 6));
        helper.runAfterDelay(LANDED, () -> {
            soft.setTarget(softPig);
            full.setTarget(fullPig);
        });
        double[] flung = new double[2];
        helper.onEachTick(() -> {
            flung[0] = Math.max(flung[0], softPig.getDeltaMovement().horizontalDistance());
            flung[1] = Math.max(flung[1], fullPig.getDeltaMovement().horizontalDistance());
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(flung[1] > FLUNG, STRIKER + " ramming at its whole force flung the pig at " + flung[1]);
            helper.assertTrue(flung[0] > 0 && flung[0] < FLUNG,
                STRIKER + " ramming at none of its force flung the pig at " + flung[0]);
        });
    }

    /** Over Java's own knockback of a hit and under the two blocks a tick of a whole ram. */
    private static final double FLUNG = 1;

    private static BlockPos pathedTo(Mob mob) {
        Path path = mob.getNavigation().getPath();
        return path == null ? null : path.getTarget();
    }

    private static Mob still(GameTestHelper helper, String kind, BlockPos where) {
        Mob mob = (Mob) PlatformMobs.createMob(BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", kind)).orElseThrow(), helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        PlatformMobs.placeAt(mob, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        mob.setNoAi(true);
        helper.getLevel().addFreshEntity(mob);
        return mob;
    }

    /** Stone over the structure, so the strikers walk on a floor their paths may end on. */
    private static void floor(GameTestHelper helper) {
        BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(7, 0, 7)).forEach(at -> helper.setBlock(at, Blocks.STONE));
    }

    private static AddonEntity striker(GameTestHelper helper, String event, BlockPos where) {
        AddonEntity striker = BehaviourGameTests.spawn(helper, STRIKER, where);
        if (striker == null) return null;

        EntityEvents.trigger(striker, event, null);
        striker.setNoAi(false);
        return striker;
    }
}
