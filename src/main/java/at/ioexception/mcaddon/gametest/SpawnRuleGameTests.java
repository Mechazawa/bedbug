package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.registry.AddonEntities;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.PoiTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/**
 * The spawn rule conditions of `tp:idler`, asked the way Java's natural spawner asks them.
 *
 * Each condition of the rule stands on a command block of its own kind, so the block under the
 * spot picks the condition a test means. Its biome filter matches no biome, so nothing spawns
 * naturally.
 */
public final class SpawnRuleGameTests {
    private static final BlockPos SPOT = new BlockPos(2, 1, 2);

    /** `minecraft:permute_type` drew a pig, which spawns in the idler's place. */
    @GameTest()
    public void aPermutedSpawnIsAnotherType(GameTestHelper helper) {
        Mob idler = trial(helper, Blocks.COMMAND_BLOCK);
        if (idler == null) {
            helper.succeed();
            return;
        }

        helper.assertFalse(allowed(idler), "the idler spawned though its rule permutes it into a pig.");
        EntityType<?> pig = AddonEntities.typeOf("minecraft:pig");
        helper.assertFalse(helper.getLevel().getEntitiesOfClass(Entity.class,
            new AABB(helper.absolutePos(SPOT)).inflate(1), entity -> entity.getType() == pig).isEmpty(),
            "no pig spawned in the idler's place.");
        helper.succeed();
    }

    /** `name<event>` keeps the idler and raises the event on it, which switches on its sitting group. */
    @GameTest()
    public void aPermutationNamingAnEventRaisesIt(GameTestHelper helper) {
        Mob idler = trial(helper, Blocks.CHAIN_COMMAND_BLOCK);
        if (idler == null) {
            helper.succeed();
            return;
        }

        helper.assertTrue(allowed(idler), "the idler's own permutation refused it.");
        helper.getLevel().addFreshEntity(idler);
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(((AddonEntity) idler).components().groups().contains("tp:idler_sitting"),
                "the permutation's event did not run on the idler.");
            helper.succeed();
        });
    }

    /** `minecraft:mob_event_filter` holds while its event is on, and not while it or every event is off. */
    @GameTest()
    public void aMobEventFilterHoldsWhileItsEventIsOn(GameTestHelper helper) {
        Mob idler = trial(helper, Blocks.REPEATING_COMMAND_BLOCK);
        if (idler == null) {
            helper.succeed();
            return;
        }

        try {
            helper.assertTrue(allowed(idler), "the idler was refused with its event on.");
            BedrockLines.run(helper, "mobevent minecraft:wandering_trader_event false");
            helper.assertFalse(allowed(idler), "the idler spawned with its event off.");
            BedrockLines.run(helper, "mobevent minecraft:wandering_trader_event true");
            BedrockLines.run(helper, "mobevent events_enabled false");
            helper.assertFalse(allowed(idler), "the idler spawned with every event off.");
        } finally {
            BedrockLines.run(helper, "mobevent events_enabled true");
            BedrockLines.run(helper, "mobevent minecraft:wandering_trader_event true");
        }
        helper.succeed();
    }

    /**
     * `minecraft:player_in_village_filter` refuses a spot within its distance of a player standing in
     * a village. The village is a bell a villager has claimed, and the game counts it a tick later.
     */
    @GameTest(maxTicks = 40)
    public void aPlayerInAVillageKeepsTheSpawnAway(GameTestHelper helper) {
        Mob idler = trial(helper, Blocks.STRUCTURE_BLOCK);
        if (idler == null) {
            helper.succeed();
            return;
        }

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos stand = helper.absolutePos(new BlockPos(5, 1, 5));
        PlatformMobs.placeAt(player, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 0, 0);
        helper.assertTrue(allowed(idler), "the idler was refused with no village near.");

        BlockPos bell = new BlockPos(6, 1, 6);
        helper.setBlock(bell, Blocks.BELL);
        helper.runAfterDelay(2, () -> {
            helper.getLevel().getPoiManager().take(type -> type.is(PoiTypeTags.VILLAGE), (type, at) -> true,
                helper.absolutePos(bell), 1);
            helper.assertFalse(allowed(idler), "the idler spawned beside a player standing in a village.");
            helper.succeed();
        });
    }

    /** An idler about to spawn naturally on top of `under`, or null with no test pack. */
    private static Mob trial(GameTestHelper helper, Block under) {
        EntityType<?> type = AddonEntities.typeOf("tp:idler");
        if (type == null) return null;

        helper.setBlock(SPOT.below(), under);
        Entity created = type.create(helper.getLevel(), EntitySpawnReason.NATURAL);
        BlockPos at = helper.absolutePos(SPOT);
        PlatformMobs.placeAt(created, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        return (Mob) created;
    }

    private static boolean allowed(Mob mob) {
        return mob.checkSpawnRules(mob.level(), EntitySpawnReason.NATURAL);
    }
}
