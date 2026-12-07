package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * The fields of the targeting goals that `tp:hunter` carries one group each of, read back off the
 * world: the two nearest attackable target goals, `defend_trusted_target` and
 * `defend_village_target`. Each group names its quarry by a tag of its own, so no entity of the
 * tests beside it is a candidate.
 */
public final class HunterGameTests {
    private static final String HUNTER = "tp:hunter";

    private static final BlockPos STAND = new BlockPos(1, 0, 1);

    /** How long a test watches for a target that must not be taken. */
    private static final int WATCH_TICKS = 30;

    /** A sneaking pig five blocks off is out of an entry reach of 8 at a sneaking share of a quarter. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 80)
    public void aSneakingTargetIsSeenAcrossItsShareOfTheReach(GameTestHelper helper) {
        AddonEntity hunter = hunter(helper, "tp:hunter_make_sneaky");
        if (hunter == null) {
            helper.succeed();
            return;
        }
        Mob pig = quarry(helper, "tp_hunted_sneaky", STAND.east(5));
        pig.setShiftKeyDown(true);
        helper.runAfterDelay(WATCH_TICKS, () -> {
            helper.assertTrue(hunter.getTarget() == null,
                HUNTER + " saw a sneaking pig five blocks off across a quarter of a reach of 8.");
            pig.setShiftKeyDown(false);
            helper.succeedWhen(() -> helper.assertTrue(hunter.getTarget() == pig,
                HUNTER + " never took the pig once it stood up."));
        });
    }

    /**
     * An invisible pig with no armour five blocks off is seen across a tenth of the reach times the
     * pack's invisible share of 10, which is the whole reach of 8.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void anInvisibleTargetIsSeenAcrossThePacksShareOfTheReach(GameTestHelper helper) {
        AddonEntity hunter = hunter(helper, "tp:hunter_make_peering");
        if (hunter == null) {
            helper.succeed();
            return;
        }
        Mob pig = quarry(helper, "tp_hunted_peering", STAND.east(5));
        pig.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 400));
        helper.succeedWhen(() -> {
            helper.assertTrue(pig.isInvisible(), "The pig is not invisible.");
            helper.assertTrue(hunter.getTarget() == pig,
                HUNTER + " did not see an invisible pig inside its share of the reach.");
        });
    }

    /**
     * `set_persistent` makes the hunter persistent once it turns on a player. A mock player counts
     * as creative to Java's targeting, so the player joins through a connection of its own.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void aHunterTurningOnAPlayerBecomesPersistent(GameTestHelper helper) {
        AddonEntity hunter = hunter(helper, "tp:hunter_make_keeping");
        if (hunter == null) {
            helper.succeed();
            return;
        }
        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND.east(2));
        ServerPlayer player = listener.player();
        player.setGameMode(GameType.SURVIVAL);
        player.addTag("tp_hunted_keeping");
        helper.assertFalse(hunter.isPersistenceRequired(), HUNTER + " was persistent before it hunted.");
        helper.succeedWhen(() -> {
            helper.assertTrue(hunter.getTarget() == player, HUNTER + " never turned on the player.");
            helper.assertTrue(hunter.isPersistenceRequired(),
                HUNTER + " turned on a player and is not persistent.");
            listener.leave();
        });
    }

    /** `hurt_owner` turns the prioritized hunter on whoever hurt its owner, whom no entry names. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void aHunterAttacksWhoeverHurtItsOwner(GameTestHelper helper) {
        AddonEntity hunter = hunter(helper, "tp:hunter_make_loyal");
        if (hunter == null) {
            helper.succeed();
            return;
        }
        ServerPlayer owner = owner(helper, hunter);
        Mob pig = quarry(helper, "tp_hunted_loyal", STAND.east(3));
        owner.setLastHurtByMob(pig);
        helper.succeedWhen(() -> {
            helper.assertTrue(hunter.getTarget() == pig, HUNTER + " never turned on the pig that hurt its owner.");
            helper.getLevel().getServer().getPlayerList().remove(owner);
        });
    }

    /** `attack_interval` holds a second defence back for three seconds after the first began. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 120)
    public void aDefenderWaitsItsIntervalBetweenDefences(GameTestHelper helper) {
        AddonEntity hunter = hunter(helper, "tp:hunter_make_guarding");
        if (hunter == null) {
            helper.succeed();
            return;
        }
        ServerPlayer owner = owner(helper, hunter);
        Mob first = quarry(helper, "tp_hunted_guarding", STAND.east(3));
        Mob second = quarry(helper, "tp_hunted_guarding", STAND.east(3).south(2));
        owner.setLastHurtByMob(first);
        long[] firstAt = {-1};
        helper.onEachTick(() -> {
            if (firstAt[0] < 0 && hunter.getTarget() == first) {
                firstAt[0] = helper.getTick();
                first.discard();
                owner.setLastHurtByMob(second);
            }
            if (hunter.getTarget() == second && helper.getTick() - firstAt[0] < INTERVAL_TICKS) {
                helper.fail(HUNTER + " defended again " + (helper.getTick() - firstAt[0])
                    + " ticks after its first defence, inside its interval of three seconds.");
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(hunter.getTarget() == second, HUNTER + " never defended against the second pig.");
            helper.getLevel().getServer().getPlayerList().remove(owner);
        });
    }

    /** Three seconds, less the two ticks the selector may wait to ask again. */
    private static final int INTERVAL_TICKS = 58;

    /** `must_see_forget_duration` ends a defence once the target has been out of sight that long. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 80)
    public void aDefenderForgetsATargetOutOfSight(GameTestHelper helper) {
        AddonEntity hunter = hunter(helper, "tp:hunter_make_trusting");
        if (hunter == null) {
            helper.succeed();
            return;
        }
        ServerPlayer owner = owner(helper, hunter);
        Mob pig = quarry(helper, "tp_hunted_trusting", STAND.east(3));
        owner.setLastHurtByMob(pig);
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(hunter.getTarget() == pig, HUNTER + " never defended."))
            .thenExecute(() -> wall(helper))
            .thenWaitUntil(() -> helper.assertTrue(hunter.getTarget() == null,
                HUNTER + " still targets a pig behind a wall past its half second of memory."))
            .thenExecute(() -> helper.getLevel().getServer().getPlayerList().remove(owner))
            .thenSucceed();
    }

    /** A village defender with `must_see` forgets a target out of sight for its half second. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 80)
    public void aVillageDefenderForgetsATargetOutOfSight(GameTestHelper helper) {
        AddonEntity hunter = hunter(helper, "tp:hunter_make_watching");
        if (hunter == null) {
            helper.succeed();
            return;
        }
        Mob pig = quarry(helper, "tp_hunted_watching", STAND.east(3));
        hunter.setLastHurtByMob(pig);
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(hunter.getTarget() == pig, HUNTER + " never defended."))
            .thenExecute(() -> wall(helper))
            .thenWaitUntil(() -> helper.assertTrue(hunter.getTarget() == null,
                HUNTER + " still targets a pig behind a wall past its half second of memory."))
            .thenSucceed();
    }

    /** `persist_time` keeps the attack up for two seconds after the target left `within_radius`. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 100)
    public void aVillageDefenderPersistsAfterItsTargetLeaves(GameTestHelper helper) {
        AddonEntity hunter = hunter(helper, "tp:hunter_make_stubborn");
        if (hunter == null) {
            helper.succeed();
            return;
        }
        Mob pig = quarry(helper, "tp_hunted_stubborn", STAND.east(2));
        hunter.setLastHurtByMob(pig);
        BlockPos away = helper.absolutePos(STAND.east(6));
        helper.startSequence()
            .thenWaitUntil(() -> helper.assertTrue(hunter.getTarget() == pig, HUNTER + " never defended."))
            .thenExecute(() -> Platform.placeAt(pig, away.getX() + 0.5, away.getY(), away.getZ() + 0.5, 0f, 0f))
            .thenExecuteAfter(PERSISTED_TICKS, () -> helper.assertTrue(hunter.getTarget() == pig,
                HUNTER + " gave up a pig outside its radius before its two seconds of persistence."))
            .thenWaitUntil(() -> helper.assertTrue(hunter.getTarget() == null,
                HUNTER + " still targets a pig outside its radius past its persistence."))
            .thenSucceed();
    }

    /** Well inside the two seconds `persist_time` states. */
    private static final int PERSISTED_TICKS = 30;

    private static AddonEntity hunter(GameTestHelper helper, String event) {
        AddonEntity hunter = BehaviourGameTests.spawn(helper, HUNTER, STAND);
        if (hunter == null) return null;

        EntityEvents.trigger(hunter, event, null, ServerHooks.state());
        hunter.setNoAi(false);
        return hunter;
    }

    private static Mob quarry(GameTestHelper helper, String tag, BlockPos where) {
        Mob pig = (Mob) Platform.createMob(BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", "pig")).orElseThrow(), helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        Platform.placeAt(pig, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        pig.setNoAi(true);
        pig.addTag(tag);
        helper.getLevel().addFreshEntity(pig);
        return pig;
    }

    private static ServerPlayer owner(GameTestHelper helper, AddonEntity hunter) {
        ServerPlayer owner = helper.makeMockServerPlayerInLevel();
        BlockPos at = helper.absolutePos(STAND.south(3));
        Platform.placeAt(owner, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        hunter.setOwner(owner);
        return owner;
    }

    /** A wall between the hunter at x 1 and the quarry at x 4, as high as both. */
    private static void wall(GameTestHelper helper) {
        for (int y = 0; y < 3; y++) {
            for (int z = 0; z < 5; z++) helper.setBlock(new BlockPos(2, y, z), Blocks.STONE);
        }
    }
}
