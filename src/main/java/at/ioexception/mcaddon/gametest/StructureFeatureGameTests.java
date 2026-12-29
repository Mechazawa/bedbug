package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.PlatformWorldgen;
import at.ioexception.mcaddon.registry.AddonEntities;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Map;

/**
 * The test pack's structure features, each placed with `/bedrock place feature` and read back block by
 * block.
 *
 * Every one places `tp:post`, a floor of three by two whose corners are gold at the structure's
 * origin, iron along x and diamond along z, with stone between, emerald over the gold and air over
 * the stone across from it. Where each corner lands says where the structure went and how it turned.
 */
public final class StructureFeatureGameTests {

    /** `tp:post_south` faces south, which is no turn: the structure runs along positive x and z. */
    @GameTest()
    public void aStructureFeaturePlacesItsStructureAtTheOrigin(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = helper.absolutePos(new BlockPos(2, 2, 2));
        set(helper, origin.offset(1, 1, 1), Blocks.GLASS);
        set(helper, origin.offset(1, 1, 0), Blocks.GLASS);
        List<String> heard = place(helper, "tp:post_south", origin);
        assertPost(helper, origin, Map.of(
            new BlockPos(0, 0, 0), Blocks.GOLD_BLOCK, new BlockPos(2, 0, 0), Blocks.IRON_BLOCK,
            new BlockPos(0, 0, 1), Blocks.DIAMOND_BLOCK, new BlockPos(1, 0, 1), Blocks.STONE,
            new BlockPos(0, 1, 0), Blocks.EMERALD_BLOCK, new BlockPos(1, 1, 1), Blocks.AIR,
            new BlockPos(1, 1, 0), Blocks.GLASS), heard);
        helper.succeed();
    }

    /**
     * `tp:post_west` turns a quarter clockwise about the origin and `tp:post_east` three quarters, and
     * `tp:post_centred` faces north turned about the structure's middle, which lands on the origin.
     */
    @GameTest()
    public void aStructureFeatureTurnsItsStructureTheWayItFaces(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos west = helper.absolutePos(new BlockPos(3, 1, 1));
        List<String> heard = place(helper, "tp:post_west", west);
        assertPost(helper, west, Map.of(new BlockPos(0, 0, 0), Blocks.GOLD_BLOCK,
            new BlockPos(0, 0, 2), Blocks.IRON_BLOCK, new BlockPos(-1, 0, 0), Blocks.DIAMOND_BLOCK), heard);

        BlockPos east = helper.absolutePos(new BlockPos(3, 3, 3));
        heard = place(helper, "tp:post_east", east);
        assertPost(helper, east, Map.of(new BlockPos(0, 0, 0), Blocks.GOLD_BLOCK,
            new BlockPos(0, 0, -2), Blocks.IRON_BLOCK, new BlockPos(1, 0, 0), Blocks.DIAMOND_BLOCK), heard);

        BlockPos centred = helper.absolutePos(new BlockPos(3, 5, 3));
        heard = place(helper, "tp:post_centred", centred);
        assertPost(helper, centred, Map.of(new BlockPos(1, 0, 1), Blocks.GOLD_BLOCK,
            new BlockPos(-1, 0, 1), Blocks.IRON_BLOCK, new BlockPos(1, 0, 0), Blocks.DIAMOND_BLOCK,
            new BlockPos(0, 0, 0), Blocks.STONE), heard);
        helper.succeed();
    }

    /**
     * `tp:post_seeking` has to stand on the ground and may only replace air, within four blocks. A
     * stone pad starts a block east of the origin with a glass block on its first cell, so the
     * nearest spot that holds is two blocks east.
     */
    @GameTest()
    public void aStructureFeatureMovesToTheNearestSpotItsConstraintsAllow(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = helper.absolutePos(new BlockPos(1, 3, 2));
        for (int x = 1; x <= 5; x++) {
            for (int z = 0; z <= 1; z++) set(helper, origin.offset(x, -1, z), Blocks.STONE);
        }
        set(helper, origin.offset(1, 0, 0), Blocks.GLASS);
        List<String> heard = place(helper, "tp:post_seeking", origin);
        assertPost(helper, origin, Map.of(new BlockPos(2, 0, 0), Blocks.GOLD_BLOCK,
            new BlockPos(4, 0, 0), Blocks.IRON_BLOCK, new BlockPos(2, 0, 1), Blocks.DIAMOND_BLOCK,
            new BlockPos(1, 0, 0), Blocks.GLASS), heard);
        helper.assertTrue(helper.getLevel().getBlockState(origin).isAir(), "the structure stayed at the origin");
        helper.succeed();
    }

    /**
     * With no ground in reach `tp:post_seeking` places nothing. `tp:post_open` checks only the blocks
     * of the structure that block motion against stone and air and needs air over its top, so it
     * places over glass where its air goes, and refuses glass under its floor and stone over its top.
     */
    @GameTest()
    public void aStructureFeatureRefusesWhereNoSpotHolds(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos floating = helper.absolutePos(new BlockPos(2, 5, 2));
        List<String> heard = place(helper, "tp:post_seeking", floating);
        assertEmpty(helper, floating, 4, "with no ground in reach", heard);

        BlockPos open = helper.absolutePos(new BlockPos(1, 1, 1));
        set(helper, open.offset(1, 0, 0), Blocks.STONE);
        set(helper, open.offset(1, 1, 1), Blocks.GLASS);
        heard = place(helper, "tp:post_open", open);
        assertPost(helper, open, Map.of(new BlockPos(0, 0, 0), Blocks.GOLD_BLOCK,
            new BlockPos(1, 1, 1), Blocks.AIR), heard);

        BlockPos underGlass = helper.absolutePos(new BlockPos(1, 1, 4));
        set(helper, underGlass.offset(2, 0, 1), Blocks.GLASS);
        heard = place(helper, "tp:post_open", underGlass);
        assertEmpty(helper, underGlass, 0, "over glass under its floor", heard);

        BlockPos buried = helper.absolutePos(new BlockPos(4, 4, 1));
        set(helper, buried.offset(0, 2, 0), Blocks.STONE);
        heard = place(helper, "tp:post_open", buried);
        assertEmpty(helper, buried, 0, "under stone over its top", heard);
        helper.succeed();
    }

    /**
     * `tp:post_level` allows no step at all halfway along any side, and `tp:post_sunk` puts its second
     * layer on the height it is given, which sinks the floor one block.
     */
    @GameTest()
    public void aStructureFeatureReadsTheGroundItsLevelAsksFor(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos flat = helper.absolutePos(new BlockPos(1, 2, 1));
        for (int x = 0; x <= 2; x++) {
            for (int z = 0; z <= 1; z++) set(helper, flat.offset(x, -1, z), Blocks.STONE);
        }
        List<String> heard = place(helper, "tp:post_level", flat);
        assertPost(helper, flat, Map.of(new BlockPos(0, 0, 0), Blocks.GOLD_BLOCK), heard);

        BlockPos stepped = helper.absolutePos(new BlockPos(1, 2, 4));
        for (int x = 0; x <= 2; x++) {
            for (int z = 0; z <= 1; z++) set(helper, stepped.offset(x, -1, z), Blocks.STONE);
        }
        set(helper, stepped.offset(2, -1, 0), Blocks.AIR);
        heard = place(helper, "tp:post_level", stepped);
        assertEmpty(helper, stepped, 0, "beside a step", heard);

        BlockPos sunk = helper.absolutePos(new BlockPos(5, 3, 2));
        heard = place(helper, "tp:post_sunk", sunk);
        assertPost(helper, sunk, Map.of(new BlockPos(0, -1, 0), Blocks.GOLD_BLOCK,
            new BlockPos(0, 0, 0), Blocks.EMERALD_BLOCK), heard);
        helper.succeed();
    }

    private static void assertPost(GameTestHelper helper, BlockPos origin, Map<BlockPos, Block> expected,
        List<String> heard) {
        expected.forEach((offset, block) -> helper.assertTrue(
            helper.getLevel().getBlockState(origin.offset(offset)).is(block),
            "expected " + block + " at " + offset.toShortString() + " but found "
                + helper.getLevel().getBlockState(origin.offset(offset)) + ": " + heard));
    }

    /**
     * No gold, iron or diamond where the structure could land from the origin within `reach` blocks
     * across, on the origin's layer and inside this test's own area.
     */
    private static void assertEmpty(GameTestHelper helper, BlockPos origin, int reach, String where,
        List<String> heard) {
        BlockPos corner = helper.absolutePos(BlockPos.ZERO);
        BlockPos from = origin.offset(-reach, 0, -reach);
        BlockPos to = origin.offset(2 + reach, 0, 1 + reach);
        for (BlockPos at : BlockPos.betweenClosed(
            new BlockPos(Math.max(from.getX(), corner.getX()), from.getY(), Math.max(from.getZ(), corner.getZ())),
            new BlockPos(Math.min(to.getX(), corner.getX() + 7), to.getY(), Math.min(to.getZ(), corner.getZ() + 7)))) {
            var state = helper.getLevel().getBlockState(at);
            helper.assertFalse(state.is(Blocks.GOLD_BLOCK) || state.is(Blocks.IRON_BLOCK)
                || state.is(Blocks.DIAMOND_BLOCK), "the structure was placed " + where + " at "
                + at.subtract(origin).toShortString() + ": " + heard);
        }
    }

    private static void set(GameTestHelper helper, BlockPos at, Block block) {
        helper.getLevel().setBlock(at, block.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static boolean noPack() {
        return AddonEntities.typeOf("tp:ember") == null || !PlatformWorldgen.convertsWorldgen();
    }

    private static List<String> place(GameTestHelper helper, String feature, BlockPos at) {
        return BedrockCommandGameTests.typed(helper,
            "place feature " + feature + " " + at.getX() + " " + at.getY() + " " + at.getZ());
    }
}
