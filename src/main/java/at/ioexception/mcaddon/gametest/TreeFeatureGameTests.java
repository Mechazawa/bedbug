package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.AddonEntities;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/**
 * The test pack's tree features, each placed with `/bedrock place feature` on a gold block over the
 * test box and read back block by block.
 */
public final class TreeFeatureGameTests {

    /**
     * `tp:tree_plain` is a trunk of five oak logs under a plain canopy from three layers below the
     * block over the trunk up to that block: two layers two wide, then two one wide, the corners left
     * to chance. It grows on gold and turns the gold under its trunk into dirt.
     */
    @GameTest()
    public void aPlainTreeGrowsItsTrunkAndCanopyOnTheGroundItNames(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = aboveTheBox(helper);
        helper.getLevel().setBlock(origin.below(), Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        List<String> heard = place(helper, "tp:tree_plain", origin);

        for (int y = 0; y < 5; y++) {
            helper.assertTrue(is(helper, origin.above(y), Blocks.OAK_LOG), "no log " + y + " up the trunk: " + heard);
        }
        helper.assertTrue(is(helper, origin.below(), Blocks.DIRT), "the gold under the trunk was not turned to dirt");

        for (int layer = -3; layer <= 0; layer++) {
            int radius = layer >= -1 ? 1 : 2;
            BlockPos middle = origin.above(5 + layer);
            for (int dx = -radius - 1; dx <= radius + 1; dx++) {
                for (int dz = -radius - 1; dz <= radius + 1; dz++) {
                    BlockPos at = middle.offset(dx, 0, dz);
                    boolean corner = Math.abs(dx) == radius && Math.abs(dz) == radius;
                    if (corner || dx == 0 && dz == 0 && layer < 0) continue;
                    boolean inside = Math.abs(dx) <= radius && Math.abs(dz) <= radius;
                    helper.assertTrue(is(helper, at, Blocks.OAK_LEAVES) == inside, (inside ? "no leaf" : "a leaf")
                        + " at " + dx + ", " + dz + " in the canopy layer " + layer);
                }
            }
        }
        helper.assertTrue(helper.getLevel().getBlockState(origin.above(6)).isAir(), "the canopy reached above its top");
        helper.succeed();
    }

    /** `tp:tree_picky` grows only on diamond, so on gold it places nothing. */
    @GameTest()
    public void aTreeGrowsOnlyOnTheGroundItNames(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = aboveTheBox(helper);
        helper.getLevel().setBlock(origin.below(), Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        List<String> heard = place(helper, "tp:tree_picky", origin);

        for (int y = 0; y < 8; y++) {
            helper.assertTrue(helper.getLevel().getBlockState(origin.above(y)).isAir(),
                "a tree grew on gold " + y + " up: " + heard);
        }
        helper.assertTrue(is(helper, origin.below(), Blocks.GOLD_BLOCK), "the refused tree changed its ground");
        helper.succeed();
    }

    /**
     * `tp:tree_giant` is a mega trunk two logs wide and eight tall under a mega pine canopy four
     * layers deep, with no branches. Java's giant trunk stops three of its columns a log short, under
 * leaves. Its widest layer, four below the block over the trunk, reaches
     * three past the trunk on every side, and the podzol it names goes under all four columns.
     */
    @GameTest()
    public void aMegaTrunkStandsTwoWideUnderItsPineCanopy(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = aboveTheBox(helper);
        for (BlockPos ground : BlockPos.betweenClosed(origin.offset(0, -1, 0), origin.offset(1, -1, 1))) {
            helper.getLevel().setBlock(ground, Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        List<String> heard = place(helper, "tp:tree_giant", origin);

        for (BlockPos column : List.of(origin, origin.east(), origin.south(), origin.south().east())) {
            int logs = column.equals(origin) ? 8 : 7;
            for (int y = 0; y < logs; y++) {
                helper.assertTrue(is(helper, column.above(y), Blocks.SPRUCE_LOG),
                    "no log " + y + " up the column at " + column.subtract(origin).toShortString() + ": " + heard);
            }
            helper.assertTrue(is(helper, column.below(), Blocks.PODZOL),
                "no podzol under the column at " + column.subtract(origin).toShortString());
            helper.assertTrue(is(helper, column.above(8), Blocks.SPRUCE_LEAVES),
                "no leaf over the column at " + column.subtract(origin).toShortString());
        }
        for (BlockPos edge : List.of(origin.offset(-3, 4, 0), origin.offset(4, 4, 1), origin.offset(0, 4, -3),
            origin.offset(1, 4, 4))) {
            helper.assertTrue(is(helper, edge, Blocks.SPRUCE_LEAVES),
                "the widest layer stopped short of " + edge.subtract(origin).toShortString());
        }
        helper.assertFalse(is(helper, origin.offset(-4, 4, 0), Blocks.SPRUCE_LEAVES),
            "the widest layer reached four out");
        helper.assertTrue(helper.getLevel().getBlockState(origin.above(9)).isAir(), "the canopy reached above its top");
        helper.succeed();
    }

    /** Two blocks over the test box, whose ceiling would stop a tree's trunk. */
    private static BlockPos aboveTheBox(GameTestHelper helper) {
        BlockPos middle = helper.absolutePos(new BlockPos(3, 0, 3));
        return new BlockPos(middle.getX(), (int) Math.ceil(helper.getBounds().maxY) + 2, middle.getZ());
    }

    private static boolean noPack() {
        return AddonEntities.typeOf("tp:ember") == null || !Platform.convertsWorldgen();
    }

    private static List<String> place(GameTestHelper helper, String feature, BlockPos at) {
        return BedrockCommandGameTests.typed(helper,
            "place feature " + feature + " " + at.getX() + " " + at.getY() + " " + at.getZ());
    }

    private static boolean is(GameTestHelper helper, BlockPos at, Block block) {
        return helper.getLevel().getBlockState(at).is(block);
    }
}
