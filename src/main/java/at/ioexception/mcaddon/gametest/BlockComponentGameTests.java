package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;

/**
 * The block components Java answers through its own tags and hooks, read back off `tp:rime`, which
 * carries each of them. Without the test pack the block is absent and each test passes unasked.
 */
public final class BlockComponentGameTests {
    private static final BlockPos FLOOR = new BlockPos(1, 1, 1);

    /** A step down a ladder, which a climb clamps to. */
    private static final double DESCENT = -0.15;

    /**
     * `minecraft:vibration_properties`, `minecraft:enchantment_power_transmitter` and
     * `minecraft:climbable` are the tags Java reads the same things from.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aBlocksVibrationEnchantingAndClimbingComponentsAreJavasTags(GameTestHelper helper) {
        Block rime = rime();
        if (rime == null) {
            helper.succeed();
            return;
        }
        BlockState state = rime.defaultBlockState();
        helper.assertTrue(state.is(BlockTags.OCCLUDES_VIBRATION_SIGNALS), "tp:rime does not occlude vibrations.");
        helper.assertTrue(state.is(BlockTags.DAMPENS_VIBRATIONS), "tp:rime does not dampen vibrations.");
        helper.assertTrue(state.is(BlockTags.ENCHANTMENT_POWER_TRANSMITTER),
            "tp:rime does not carry an enchanting table's power.");
        helper.assertTrue(state.is(BlockTags.CLIMBABLE), "tp:rime cannot be climbed.");
        helper.succeed();
    }

    /** `minecraft:neighbor_change` reaches the custom component for the sides it names alone. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 20)
    public void aNeighbourChangingReachesTheCustomComponentOnlyFromTheSidesNamed(GameTestHelper helper) {
        Block rime = rime();
        if (rime == null) {
            helper.succeed();
            return;
        }
        BlockPos at = FLOOR.above();
        helper.setBlock(FLOOR, Blocks.STONE);
        helper.setBlock(at, rime);
        helper.setBlock(at.east(), Blocks.STONE);
        helper.assertBlockPresent(Blocks.STONE, FLOOR);

        helper.setBlock(at.above(), Blocks.STONE);
        helper.succeedWhen(() -> helper.assertBlockPresent(Blocks.GOLD_BLOCK, FLOOR));
    }

    /**
     * A sneaking player stays put on a ladder and slides down a pack's climbable block that does not
     * set `can_hold_position_while_sneaking`.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aSneakingPlayerSlidesDownAClimbableBlockThatDoesNotHoldIt(GameTestHelper helper)
        throws ReflectiveOperationException {
        Block rime = rime();
        if (rime == null) {
            helper.succeed();
            return;
        }
        BlockPos ladder = FLOOR.above();
        BlockPos slide = ladder.east(2);
        helper.setBlock(FLOOR, Blocks.STONE);
        helper.setBlock(FLOOR.east(2), Blocks.STONE);
        helper.setBlock(ladder.south(), Blocks.STONE);
        helper.setBlock(ladder, Blocks.LADDER);
        helper.setBlock(slide, rime);

        helper.assertTrue(climb(helper, ladder) == 0, "A sneaking player slid down a ladder.");
        helper.assertTrue(climb(helper, slide) < 0, "A sneaking player held on to tp:rime.");
        helper.succeed();
    }

    /** The vertical speed Java leaves a sneaking player falling through the block at `where`. */
    private static double climb(GameTestHelper helper, BlockPos where) throws ReflectiveOperationException {
        Player player = Platform.mockPlayer(helper);
        BlockPos at = helper.absolutePos(where);
        player.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        player.setShiftKeyDown(true);
        Method handle = LivingEntity.class.getDeclaredMethod("handleOnClimbable", Vec3.class);
        handle.setAccessible(true);
        return ((Vec3) handle.invoke(player, new Vec3(0, DESCENT, 0))).y;
    }

    private static Block rime() {
        return BuiltInRegistries.BLOCK.getOptional(Platform.id("tp", "rime")).orElse(null);
    }
}
