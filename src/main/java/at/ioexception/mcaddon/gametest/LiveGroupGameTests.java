package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.bedrock.behaviour.Families;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Components the test pack's `tp:trailer` states only inside a component group, read back once the
 * group is on.
 *
 * Mojang writes each of these in a group in its own entities, so a reader that asks the top level
 * alone never sees them on a pack shaped like Mojang's. The trailer states none of them at the top.
 */
public final class LiveGroupGameTests {
    private static final String TRAILER = "tp:trailer";
    private static final BlockPos STAND = new BlockPos(1, 1, 1);

    /** Past one sensor pass, which is when the sensors and the published flags are worked out. */
    private static final int SENSED = 12;

    private static AddonEntity trailer(GameTestHelper helper, String event) {
        return trailer(helper, event, STAND);
    }

    private static AddonEntity trailer(GameTestHelper helper, String event, BlockPos where) {
        AddonEntity trailer = BehaviourGameTests.spawn(helper, TRAILER, where);
        if (trailer != null) EntityEvents.trigger(trailer, event, null, ServerHooks.state());
        return trailer;
    }

    /** A still pig, whose type Java names differently across versions, so it is found by its id. */
    private static Mob pig(GameTestHelper helper, BlockPos where) {
        Mob pig = (Mob) Platform.createMob(BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", "pig")).orElseThrow(), helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        Platform.placeAt(pig, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        pig.setNoAi(true);
        helper.getLevel().addFreshEntity(pig);
        return pig;
    }

    private static ServerPlayer holding(GameTestHelper helper, ItemStack held) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        return player;
    }

    /**
     * `minecraft:bribeable`, `minecraft:healable`, `minecraft:equippable` and `minecraft:breedable`
     * each answer a click.
     */
    @GameTest()
    public void aGroupsBribeHealAndEquipAnswerAClick(GameTestHelper helper) {
        AddonEntity trailer = trailer(helper, "tp:trailer_handle");
        if (trailer == null) {
            helper.succeed();
            return;
        }

        ServerPlayer briber = holding(helper, new ItemStack(Items.EMERALD));
        Platform.interactOn(briber, trailer, InteractionHand.MAIN_HAND);
        helper.assertTrue(trailer.getOwner() == briber, TRAILER + " took no bribe with its bribeable group on.");

        trailer.setHealth(2);
        ServerPlayer feeder = holding(helper, new ItemStack(Items.APPLE));
        Platform.interactOn(feeder, trailer, InteractionHand.MAIN_HAND);
        helper.assertTrue(trailer.getHealth() == 6,
            TRAILER + " healed to " + trailer.getHealth() + " of 6 from an apple with its healable group on.");

        ServerPlayer saddler = holding(helper, new ItemStack(Items.SADDLE));
        Platform.interactOn(saddler, trailer, InteractionHand.MAIN_HAND);
        boolean saddled = java.util.Arrays.stream(EquipmentSlot.values())
            .anyMatch(slot -> trailer.getItemBySlot(slot).is(Items.SADDLE));
        helper.assertTrue(saddled, TRAILER + " took no saddle with its equippable group on.");

        ServerPlayer breeder = holding(helper, new ItemStack(Items.WHEAT));
        Platform.interactOn(breeder, trailer, InteractionHand.MAIN_HAND);
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(Boolean.TRUE.equals(trailer.value("is_in_love")),
                TRAILER + " fed wheat published no is_in_love with its breedable group on.");
            helper.succeed();
        });
    }

    /**
     * `minecraft:area_attack`, `minecraft:group_size` and `minecraft:type_family` publish what the
     * drawing side and the filters read, and the families go again with the group.
     */
    @GameTest(maxTicks = 40)
    public void aGroupsPublishedFlagsAndFamiliesFollowTheGroup(GameTestHelper helper) {
        AddonEntity trailer = trailer(helper, "tp:trailer_flag");
        if (trailer == null) {
            helper.succeed();
            return;
        }

        helper.runAfterDelay(SENSED, () -> {
            helper.assertTrue(Boolean.TRUE.equals(trailer.value("can_damage_nearby_mobs")),
                TRAILER + " did not publish can_damage_nearby_mobs with its area attack group on.");
            helper.assertTrue(trailer.value("group_size") != null,
                TRAILER + " counted no group size with its group_size group on.");
            helper.assertTrue(Families.of(trailer).contains("tp_flagged")
                    && Boolean.TRUE.equals(trailer.value("family.tp_flagged")),
                TRAILER + " is not in the family its group names.");
            EntityEvents.trigger(trailer, "tp:trailer_unflag", null, ServerHooks.state());
            helper.assertTrue(!Families.of(trailer).contains("tp_flagged")
                    && Boolean.FALSE.equals(trailer.value("family.tp_flagged")),
                TRAILER + " stayed in the family its group named after the group left.");
            helper.succeed();
        });
    }

    /** `minecraft:custom_hit_test` widens what a click reaches while its group is on. */
    @GameTest()
    public void aGroupsHitBoxesWidenThePickRadius(GameTestHelper helper) {
        AddonEntity trailer = BehaviourGameTests.spawn(helper, TRAILER, STAND);
        if (trailer == null) {
            helper.succeed();
            return;
        }

        float plain = trailer.getPickRadius();
        EntityEvents.trigger(trailer, "tp:trailer_flag", null, ServerHooks.state());
        helper.assertTrue(trailer.getPickRadius() > plain + 1,
            TRAILER + " reaches " + trailer.getPickRadius() + " with a four block hit box in its group.");
        helper.succeed();
    }

    /** `minecraft:attack_cooldown` refuses a new target for its time after the last one went. */
    @GameTest()
    public void aGroupsAttackCooldownHoldsOffTheNextTarget(GameTestHelper helper) {
        AddonEntity trailer = trailer(helper, "tp:trailer_flag");
        if (trailer == null) {
            helper.succeed();
            return;
        }

        Mob first = pig(helper, STAND.east(2));
        Mob second = pig(helper, STAND.east(3));
        trailer.setTarget(first);
        trailer.setTarget(null);
        trailer.setTarget(second);
        helper.assertTrue(trailer.getTarget() == null,
            TRAILER + " took a new target straight after losing one, with its attack cooldown group on.");
        helper.succeed();
    }

    /**
     * `minecraft:on_friendly_anger`, `minecraft:block_sensor` and `minecraft:rail_sensor` raise their
     * events while their group is on.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void aGroupsSensorsRaiseTheirEvents(GameTestHelper helper) {
        helper.setBlock(STAND.below(), Blocks.STONE);
        helper.setBlock(STAND.west(), Blocks.REDSTONE_BLOCK);
        helper.setBlock(STAND, Blocks.POWERED_RAIL);
        AddonEntity watcher = trailer(helper, "tp:trailer_sense");
        AddonEntity angry = trailer(helper, "tp:trailer_sense", STAND.east(3));
        if (watcher == null || angry == null) {
            helper.succeed();
            return;
        }

        angry.setTarget(pig(helper, STAND.east(5)));
        BlockPos gold = helper.absolutePos(STAND.north(2));
        AddonEntity.noticeBlockBroken(helper.getLevel(), gold, Blocks.GOLD_BLOCK.defaultBlockState());
        helper.runAfterDelay(SENSED, () -> {
            helper.assertTrue(Boolean.TRUE.equals(watcher.value("tp:heard_block")),
                TRAILER + " did not hear a gold block break with its block sensor group on.");
            helper.assertTrue(Boolean.TRUE.equals(watcher.value("tp:heard_kin")),
                TRAILER + " did not notice its kin take a target with its friendly anger group on.");
            helper.assertTrue(Boolean.TRUE.equals(watcher.value("tp:railed")),
                TRAILER + " raised no on_activate on a powered rail with its rail sensor group on.");
            helper.succeed();
        });
    }

    /** `minecraft:behavior.controlled_by_player` and `minecraft:boostable` steer and boost the mount. */
    @GameTest()
    public void aGroupsMountSpeedAndBoostReachTheRider(GameTestHelper helper) {
        AddonEntity trailer = trailer(helper, "tp:trailer_ride");
        if (trailer == null) {
            helper.succeed();
            return;
        }

        ServerPlayer rider = holding(helper, new ItemStack(Items.CARROT_ON_A_STICK));
        helper.assertTrue(rider.startRiding(trailer, true, false), TRAILER + " would not carry a rider.");
        helper.assertTrue(trailer.getRiddenSpeed(rider) > 0.5f,
            TRAILER + " is ridden at " + trailer.getRiddenSpeed(rider) + ", not three times its speed.");
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(rider.getMainHandItem().is(Items.FISHING_ROD),
                TRAILER + " spent no boost item with its boostable group on.");
            helper.succeed();
        });
    }
}
