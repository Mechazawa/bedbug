package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Components read back off `tp:tinker`, a plain mob carrying one group for each. */
public final class TinkerGameTests {
    private static final String TINKER = "tp:tinker";

    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** A batch of its own, so moving the overworld's clock here reaches no other test. */
    private static final String TIME_MARKER = "mcaddon:gametest/time_marker";

    /** A target in reach is hit, and one out of reach is neither hit nor walked to. */
    @GameTest(structure = EMPTY, maxTicks = 60)
    public void aMemoryMeleeAttackHitsATargetInReachAndWalksToNone(GameTestHelper helper) {
        floor(helper);
        AddonEntity near = tinker(helper, "striking", new BlockPos(1, 1, 1));
        if (near == null) {
            helper.succeed();
            return;
        }
        AddonEntity far = tinker(helper, "striking", new BlockPos(1, 1, 6));
        Mob nearPig = still(helper, new BlockPos(2, 1, 1));
        Mob farPig = still(helper, new BlockPos(6, 1, 6));
        near.setTarget(nearPig);
        far.setTarget(farPig);
        Vec3 farStart = far.position();

        helper.runAfterDelay(40, () -> {
            helper.assertTrue(nearPig.getHealth() < nearPig.getMaxHealth(),
                TINKER + " never hit the pig beside it.");
            helper.assertTrue(farPig.getHealth() == farPig.getMaxHealth(),
                TINKER + " hit a pig five blocks off.");
            helper.assertTrue(far.position().distanceTo(farStart) < 0.5,
                TINKER + " walked towards a pig out of reach.");
            helper.succeed();
        });
    }

    /** Brittle ice cracks under a plain mob and holds under one carrying the component. */
    @GameTest(structure = EMPTY, maxTicks = 160)
    public void brittleIceHoldsUnderAnEntityThatMayStandOnIt(GameTestHelper helper) {
        //? if >=26.4 {
        /*floor(helper);
        BlockPos plainIce = new BlockPos(1, 0, 1);
        BlockPos keptIce = new BlockPos(6, 0, 6);
        helper.setBlock(plainIce, Blocks.BRITTLE_ICE);
        helper.setBlock(keptIce, Blocks.BRITTLE_ICE);
        AddonEntity plain = BehaviourGameTests.spawn(helper, TINKER, plainIce.above());
        if (plain == null) {
            helper.succeed();
            return;
        }
        plain.setNoAi(false);
        tinker(helper, "icebound", keptIce.above());

        helper.runAfterDelay(140, () -> {
            helper.assertFalse(helper.getBlockState(plainIce).is(Blocks.BRITTLE_ICE)
                && helper.getBlockState(plainIce).getValue(net.minecraft.world.level.block.CrackingIceBlock.AGE) == 0,
                "Brittle ice under a plain " + TINKER + " never cracked.");
            helper.assertTrue(helper.getBlockState(keptIce).is(Blocks.BRITTLE_ICE)
                && helper.getBlockState(keptIce).getValue(net.minecraft.world.level.block.CrackingIceBlock.AGE) == 0,
                "Brittle ice cracked under " + TINKER + " carrying minecraft:can_stand_on_brittle_ice.");
            helper.succeed();
        });
        *///?} else {
        // Java has no brittle ice before 26.4.
        helper.succeed();
        //?}
    }

    /** The rotation is the head's once the look has run, where a plain mob's stays where it was. */
    @GameTest(structure = EMPTY, maxTicks = 40)
    public void theRotationFollowsTheHeadWhereTheComponentSays(GameTestHelper helper) {
        floor(helper);
        AddonEntity swivelling = tinker(helper, "swivelling", new BlockPos(1, 1, 1));
        if (swivelling == null) {
            helper.succeed();
            return;
        }
        AddonEntity plain = BehaviourGameTests.spawn(helper, TINKER, new BlockPos(1, 1, 5));
        plain.setNoAi(false);
        helper.onEachTick(() -> {
            lookEastAndAhead(swivelling);
            lookEastAndAhead(plain);
        });

        helper.runAfterDelay(20, () -> {
            helper.assertTrue(Math.abs(swivelling.getYHeadRot()) > 20,
                TINKER + " never turned its head.");
            helper.assertTrue(Math.abs(Mth.wrapDegrees(swivelling.getYRot() - swivelling.getYHeadRot())) < 1,
                TINKER + " with minecraft:entity_rotation_always_follows_head faces " + swivelling.getYRot()
                    + " with its head at " + swivelling.getYHeadRot() + ".");
            helper.assertTrue(Math.abs(Mth.wrapDegrees(plain.getYRot())) < 1,
                "A plain " + TINKER + " turned to " + plain.getYRot() + " with its head.");
            helper.succeed();
        });
    }

    /** Half way between ahead and to the east, at the height of the eyes, so no clamp of Java's comes in. */
    private static void lookEastAndAhead(Mob looker) {
        looker.getLookControl().setLookAt(looker.getX() - 3, looker.getEyeY(), looker.getZ() + 3, 30, 30);
    }

    /** A look up stops at the highest pitch `pitch_limits` allows, where no limit lets it go higher. */
    @GameTest(structure = EMPTY, maxTicks = 40)
    public void aSphericalLookStaysInsideItsPitchLimits(GameTestHelper helper) {
        floor(helper);
        AddonEntity limited = tinker(helper, "spherical", new BlockPos(1, 1, 1));
        if (limited == null) {
            helper.succeed();
            return;
        }
        AddonEntity free = tinker(helper, "spherical_near", new BlockPos(5, 1, 1));
        helper.onEachTick(() -> {
            for (Mob looker : new Mob[] {limited, free}) {
                looker.getLookControl().setLookAt(looker.getX(), looker.getEyeY() + 10, looker.getZ() + 1, 40, 40);
            }
        });

        helper.runAfterDelay(20, () -> {
            helper.assertTrue(Math.abs(limited.getXRot() + 20) < 0.01,
                TINKER + " with a pitch limit of -20 looks up at " + limited.getXRot() + ".");
            helper.assertTrue(free.getXRot() < -70,
                TINKER + " with no pitch limit looks up only to " + free.getXRot() + ".");
            helper.succeed();
        });
    }

    /**
     * With nothing to look at, a pitch outside the limits comes back to the nearest one at
     * `pitch_recovery_speed`, 60 degrees a second, which is three a tick.
     */
    @GameTest(structure = EMPTY, maxTicks = 40)
    public void anIdleSphericalLookBringsItsPitchBackAtItsRecoverySpeed(GameTestHelper helper) {
        floor(helper);
        AddonEntity limited = tinker(helper, "spherical", new BlockPos(1, 1, 1));
        if (limited == null) {
            helper.succeed();
            return;
        }
        helper.runAfterDelay(2, () -> limited.setXRot(60));
        helper.runAfterDelay(7, () -> helper.assertTrue(limited.getXRot() > 35 && limited.getXRot() < 58,
            TINKER + " brought its pitch from 60 to " + limited.getXRot() + " in five ticks."));
        helper.runAfterDelay(25, () -> {
            helper.assertTrue(Math.abs(limited.getXRot() - 20) < 0.01,
                TINKER + " left its pitch at " + limited.getXRot() + " where its limit is 20.");
            helper.succeed();
        });
    }

    /**
     * The turn is the average of the look's two speeds, and past `reference_distance` it slows by
     * that distance over the distance to the point. Both turn a quarter circle to a point 32 blocks
     * east, at 40 degrees a tick, and the one with a reference distance of 4 at five.
     */
    @GameTest(structure = EMPTY, maxTicks = 40)
    public void aSphericalLookSlowsPastItsReferenceDistance(GameTestHelper helper) {
        floor(helper);
        AddonEntity near = tinker(helper, "spherical_near", new BlockPos(1, 1, 1));
        if (near == null) {
            helper.succeed();
            return;
        }
        AddonEntity far = tinker(helper, "spherical_far", new BlockPos(1, 1, 5));
        helper.onEachTick(() -> {
            for (Mob looker : new Mob[] {near, far}) {
                looker.getLookControl().setLookAt(looker.getX() + 32, looker.getEyeY(), looker.getZ(), 40, 40);
            }
        });

        helper.runAfterDelay(8, () -> {
            helper.assertTrue(Math.abs(Mth.wrapDegrees(near.getYHeadRot() + 90)) < 1,
                TINKER + " turning at 40 degrees a tick faces " + near.getYHeadRot() + " after eight ticks.");
            float turned = Math.abs(Mth.wrapDegrees(far.getYHeadRot()));
            helper.assertTrue(turned > 10 && turned < 50,
                TINKER + " slowed by its reference distance turned " + turned + " degrees in eight ticks.");
            helper.succeed();
        });
    }

    /**
     * Noon passed fires its event once, though two identical entries name it; midnight, named
     * without a namespace, fires only once the clock passes it; and noon on the End's clock, which
     * Java's time markers never name, fires nothing.
     */
    @GameTest(structure = EMPTY, maxTicks = 60, environment = TIME_MARKER)
    public void aTimeMarkerFiresItsEventWhenTheClockPassesIt(GameTestHelper helper) {
        floor(helper);
        AddonEntity tinker = tinker(helper, "chiming", new BlockPos(1, 1, 1));
        if (tinker == null) {
            helper.succeed();
            return;
        }
        helper.runAfterDelay(5, () -> addUntil(helper, 6005));
        helper.runAfterDelay(10, () -> {
            helper.assertTrue(count(tinker, "tp:chimes") == 1,
                TINKER + " heard noon " + count(tinker, "tp:chimes") + " times passing it once.");
            helper.assertTrue(count(tinker, "tp:tolls") == 0,
                TINKER + " heard midnight or the End's noon before the clock reached midnight.");
            addUntil(helper, 18005);
        });
        helper.runAfterDelay(15, () -> {
            helper.assertTrue(count(tinker, "tp:tolls") == 1,
                TINKER + " heard midnight " + count(tinker, "tp:tolls") + " times passing it once.");
            helper.assertTrue(count(tinker, "tp:chimes") == 1,
                TINKER + " heard noon again between noon and midnight.");
            helper.succeed();
        });
    }

    private static int count(AddonEntity tinker, String property) {
        return tinker.value(property) instanceof Number held ? held.intValue() : 0;
    }

    /** Moves the overworld's clock forward to the given time of day. */
    private static void addUntil(GameTestHelper helper, long timeOfDay) {
        MinecraftServer server = helper.getLevel().getServer();
        long now = Platform.dayTime(helper.getLevel()) % 24000;
        long ahead = Math.floorMod(timeOfDay - now, 24000L);
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time add " + ahead);
    }

    private static void floor(GameTestHelper helper) {
        BlockPos.betweenClosed(BlockPos.ZERO, new BlockPos(7, 0, 7)).forEach(at -> helper.setBlock(at, Blocks.STONE));
    }

    private static Mob still(GameTestHelper helper, BlockPos where) {
        Mob mob = (Mob) Platform.createMob(BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", "pig")).orElseThrow(), helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        Platform.placeAt(mob, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        mob.setNoAi(true);
        helper.getLevel().addFreshEntity(mob);
        return mob;
    }

    private static AddonEntity tinker(GameTestHelper helper, String group, BlockPos where) {
        AddonEntity tinker = BehaviourGameTests.spawn(helper, TINKER, where);
        if (tinker == null) return null;

        EntityEvents.trigger(tinker, "tp:tinker_make_" + group, null, ServerHooks.state());
        tinker.setNoAi(false);
        return tinker;
    }
}
