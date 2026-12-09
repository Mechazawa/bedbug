package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.function.Consumer;

/**
 * Named block ticks, neighbour changes, vibration properties, `Dimension.spawnXp` and the owner of a
 * tamed animal, each read back through the test pack's `blocks.js`. Without the test pack's script
 * each test passes unasked.
 */
public final class BlockScriptGameTests {
    private static final BlockPos STAND = new BlockPos(1, 1, 1);
    private static final BlockPos TOTEM = new BlockPos(3, 1, 3);

    /** The ticks a probe takes to be delivered and answered. */
    private static final int DELIVERED = 3;

    /** `minecraft:vibration_properties` answers from the two block tags Java reads vibrations off. */
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aBlocksVibrationPropertiesAreJavasVibrationTags(GameTestHelper helper) {
        Block rime = block("rime");
        if (ServerHooks.scripts() == null || rime == null) {
            helper.succeed();
            return;
        }
        BlockPos stone = TOTEM.east();
        BlockPos carpet = TOTEM.east(2);
        helper.setBlock(TOTEM, rime);
        helper.setBlock(stone, Blocks.STONE);
        helper.setBlock(carpet, BuiltInRegistries.BLOCK.getOptional(Platform.id("minecraft", "white_carpet"))
            .orElseThrow());
        ServerPlayer player = standing(helper);
        run(helper, player, "tp:vibration", coordinates(helper.absolutePos(TOTEM)));
        run(helper, player, "tp:vibration", coordinates(helper.absolutePos(stone)));
        run(helper, player, "tp:vibration", coordinates(helper.absolutePos(carpet)));
        helper.runAfterDelay(DELIVERED, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            expectTag(helper, player, "tp_vibration_true_true");
            expectTag(helper, player, "tp_vibration_none_false");
            expectTag(helper, player, "tp_vibration_true_false");
            helper.succeed();
        });
    }

    /** `Dimension.spawnXp` drops that much experience and refuses an amount outside 1 to 12000. */
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aScriptSpawnsExperienceWithinItsBounds(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(TOTEM);
        probe(helper, "tp:spawn_xp", coordinates(at), player -> {
            expectTag(helper, player, "tp_xp_none_ArgumentOutOfBoundsError");
            expectTag(helper, player, "tp_xp_lot_ArgumentOutOfBoundsError");
            helper.assertValueEqual(AbacusGameTests.experienceIn(helper, new AABB(at).inflate(2)), 7,
                "the experience spawned");
        }, helper::succeed);
    }

    /** A tamed wolf names the player it is tamed to, and a wild one has no `minecraft:is_tamed`. */
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aTamedAnimalNamesThePlayerItIsTamedTo(GameTestHelper helper) {
        if (ServerHooks.scripts() == null) {
            helper.succeed();
            return;
        }
        ServerPlayer player = standing(helper);
        EntityType<?> wolf = BuiltInRegistries.ENTITY_TYPE.getOptional(Platform.id("minecraft", "wolf")).orElseThrow();
        TamableAnimal tame = (TamableAnimal) helper.spawn(wolf, TOTEM);
        Entity wild = helper.spawn(wolf, TOTEM.east());
        tame.tame(player);
        tame.addTag("tp_tame_wolf");
        wild.addTag("tp_wild_wolf");
        run(helper, player, "tp:tamed", "");
        helper.runAfterDelay(DELIVERED, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            expectTag(helper, player, "tp_tame_true_true");
            expectTag(helper, player, "tp_wild_false_true");
            helper.succeed();
        });
    }

    /**
     * Runs a probe as a player standing in the test, checks what it left once it is answered, and then
     * hands over to `then`.
     */
    private static void probe(GameTestHelper helper, String id, String message, Consumer<ServerPlayer> check,
        Runnable then) {
        if (ServerHooks.scripts() == null) {
            helper.succeed();
            return;
        }
        ServerPlayer player = standing(helper);
        run(helper, player, id, message);
        helper.runAfterDelay(DELIVERED, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            check.accept(player);
            then.run();
        });
    }

    private static ServerPlayer standing(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos at = helper.absolutePos(STAND);
        Platform.placeAt(player, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        return player;
    }

    private static void run(GameTestHelper helper, ServerPlayer player, String id, String message) {
        BedrockLines.run(helper, Platform.commandSourceOf(player, helper.getLevel()),
            "scriptevent " + id + (message.isEmpty() ? "" : " " + message));
    }

    private static String coordinates(BlockPos at) {
        return at.getX() + " " + at.getY() + " " + at.getZ();
    }

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getOptional(Platform.id("tp", name)).orElse(null);
    }

    private static void expectTag(GameTestHelper helper, Entity entity, String tag) {
        helper.assertTrue(Platform.tagsOf(entity).contains(tag),
            "The pack's script left " + Platform.tagsOf(entity) + " rather than " + tag + ".");
    }
}
