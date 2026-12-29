package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.PlatformWorldgen;
import at.ioexception.mcaddon.registry.AddonEntities;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;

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

    /**
     * `tp:tree_vined` hangs a vine off every open side of its trunk and runs glowstone two blocks
     * down from every open side of its canopy. The two logs under the canopy have four open sides
     * each, and the middle of each edge of the lowest two canopy layers, two layers wide, has one.
     */
    @GameTest()
    public void aTreesDecorationsHangOffItsTrunkAndItsCanopy(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = aboveTheBox(helper);
        helper.getLevel().setBlock(origin.below(), Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        List<String> heard = place(helper, "tp:tree_vined", origin);

        for (int y = 0; y < 2; y++) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockState vine = helper.getLevel().getBlockState(origin.above(y).relative(side));
                boolean facing = vine.is(Blocks.VINE)
                    && vine.getValue(VineBlock.getPropertyForFace(side.getOpposite()));
                helper.assertTrue(facing,
                    "no vine facing the trunk " + side + " of log " + y + ": " + vine + " " + heard);
            }
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int y = 2; y <= 3; y++) {
                helper.assertTrue(is(helper, origin.above(y).relative(side, 3), Blocks.GLOWSTONE),
                    "no glowstone " + side + " of the canopy layer " + y);
            }
            helper.assertTrue(helper.getLevel().getBlockState(origin.relative(side, 3)).isAir(),
                "the canopy's decoration ran more than two blocks down " + side);
        }
        helper.succeed();
    }

    /**
     * `tp:tree_through` may replace glass and grow past stone. Its trunk of five birch logs replaces
     * the glass in its way and leaves the stone, which Java's own rule would let neither through.
     */
    @GameTest()
    public void aTreeReplacesWhatItsListsNameAndGrowsPastTheRest(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = aboveTheBox(helper);
        helper.getLevel().setBlock(origin.below(), Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        helper.getLevel().setBlock(origin.above(1), Blocks.GLASS.defaultBlockState(), Block.UPDATE_CLIENTS);
        helper.getLevel().setBlock(origin.above(3), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        List<String> heard = place(helper, "tp:tree_through", origin);

        for (int y : List.of(0, 1, 2, 4)) {
            helper.assertTrue(is(helper, origin.above(y), Blocks.BIRCH_LOG), "no log " + y + " up the trunk: " + heard);
        }
        helper.assertTrue(is(helper, origin.above(3), Blocks.STONE),
            "the trunk replaced the stone it may only grow past");
        helper.succeed();
    }

    /**
     * `tp:tree_clustered` lays gold in place of diamond in a cluster of radius one at each corner of
     * its trunk, and on its base block under the trunk. Every other block of the diamond floor stays.
     */
    @GameTest()
    public void aBaseClusterLaysTheBaseBlockRoundTheTrunksCorners(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = aboveTheBox(helper);
        for (BlockPos floor : BlockPos.betweenClosed(origin.offset(-3, -1, -3), origin.offset(3, -1, 3))) {
            helper.getLevel().setBlock(floor, Blocks.DIAMOND_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        List<String> heard = place(helper, "tp:tree_clustered", origin);

        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                boolean clustered = dx == 0 && dz == 0;
                for (int cx : List.of(-1, 1)) {
                    for (int cz : List.of(-1, 1)) {
                        clustered |= Math.abs(dx - cx) + Math.abs(dz - cz) <= 1;
                    }
                }
                Block expected = clustered ? Blocks.GOLD_BLOCK : Blocks.DIAMOND_BLOCK;
                helper.assertTrue(is(helper, origin.offset(dx, -1, dz), expected),
                    (clustered ? "no gold" : "gold") + " at " + dx + ", " + dz + ": " + heard);
            }
        }
        helper.succeed();
    }

    /**
     * `tp:tree_leaning` is an acacia trunk six logs tall leaning two steps from two logs below its top
     * with no diagonal growth: each step lays a log beside the last before it rises, so the top two
     * logs stand one and two columns out with the log under the first step still upright.
     */
    @GameTest()
    public void anAcaciaTrunkLeansWhereAndHowFarItsLeanSays(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = aboveTheBox(helper);
        helper.getLevel().setBlock(origin.below(), Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        List<String> heard = place(helper, "tp:tree_leaning", origin);

        for (int y = 0; y < 5; y++) {
            helper.assertTrue(is(helper, origin.above(y), Blocks.ACACIA_LOG),
                "no log " + y + " up the trunk: " + heard);
        }
        helper.assertFalse(is(helper, origin.above(5), Blocks.ACACIA_LOG), "the trunk grew straight to its top");
        Direction lean = Direction.Plane.HORIZONTAL.stream()
            .filter(side -> is(helper, origin.above(4).relative(side), Blocks.ACACIA_LOG)).findFirst().orElse(null);
        helper.assertTrue(lean != null, "no log beside the trunk where the lean starts");
        helper.assertTrue(is(helper, origin.above(5).relative(lean), Blocks.ACACIA_LOG), "no log over the first step");
        helper.assertTrue(is(helper, origin.above(5).relative(lean, 2), Blocks.ACACIA_LOG), "no second step");
        helper.assertFalse(is(helper, origin.above(3).relative(lean), Blocks.ACACIA_LOG), "the lean started low");
        helper.succeed();
    }

    /**
     * `tp:tree_fallen_vined` is a fallen trunk whose decoration hangs a vine off every open side of
     * the log lying on the ground, each facing the log it hangs from.
     */
    @GameTest()
    public void aFallenTrunksDecorationHangsOffTheLyingLog(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = aboveTheBox(helper);
        for (BlockPos floor : BlockPos.betweenClosed(origin.offset(-8, -1, -8), origin.offset(8, -1, 8))) {
            helper.getLevel().setBlock(floor, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        List<String> heard = place(helper, "tp:tree_fallen_vined", origin);

        int vines = 0;
        for (BlockPos at : BlockPos.betweenClosed(origin.offset(-8, 0, -8), origin.offset(8, 1, 8))) {
            BlockState vine = helper.getLevel().getBlockState(at);
            if (!vine.is(Blocks.VINE)) continue;
            vines++;
            boolean hangsOffALog = Direction.Plane.HORIZONTAL.stream().anyMatch(side ->
                vine.getValue(VineBlock.getPropertyForFace(side)) && is(helper, at.relative(side), Blocks.OAK_LOG));
            helper.assertTrue(hangsOffALog, "a vine faces no log at " + at.subtract(origin).toShortString());
        }
        helper.assertTrue(vines > 0, "no vine hangs off the fallen log: " + heard);
        helper.succeed();
    }

    /**
     * `tp:tree_poplar` grows from 26.3 only: a trunk of eight logs with a support log on each of its
     * four sides at the sixth log, two below its top, under a poplar canopy.
     */
    @GameTest()
    public void aPoplarCarriesItsSupportLogsUnderItsCanopy(GameTestHelper helper) {
        if (noPack() || !PlatformWorldgen.growsPoplars()) {
            helper.succeed();
            return;
        }

        BlockPos origin = aboveTheBox(helper);
        helper.getLevel().setBlock(origin.below(), Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        List<String> heard = place(helper, "tp:tree_poplar", origin);

        for (int y = 0; y < 8; y++) {
            helper.assertTrue(is(helper, origin.above(y), Blocks.OAK_LOG), "no log " + y + " up the trunk: " + heard);
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockState support = helper.getLevel().getBlockState(origin.above(5).relative(side));
            helper.assertTrue(support.is(Blocks.OAK_LOG) && support.getValue(RotatedPillarBlock.AXIS) == side.getAxis(),
                "no support log lying " + side + ": " + support);
        }
        helper.assertTrue(is(helper, origin.above(8), Blocks.OAK_LEAVES), "no canopy over the trunk");
        helper.succeed();
    }

    /** Two blocks over the test box, whose ceiling would stop a tree's trunk. */
    private static BlockPos aboveTheBox(GameTestHelper helper) {
        BlockPos middle = helper.absolutePos(new BlockPos(3, 0, 3));
        return new BlockPos(middle.getX(), (int) Math.ceil(helper.getBounds().maxY) + 2, middle.getZ());
    }

    private static boolean noPack() {
        return AddonEntities.typeOf("tp:ember") == null || !PlatformWorldgen.convertsWorldgen();
    }

    private static List<String> place(GameTestHelper helper, String feature, BlockPos at) {
        return BedrockCommandGameTests.typed(helper,
            "place feature " + feature + " " + at.getX() + " " + at.getY() + " " + at.getZ());
    }

    private static boolean is(GameTestHelper helper, BlockPos at, Block block) {
        return helper.getLevel().getBlockState(at).is(block);
    }
}
