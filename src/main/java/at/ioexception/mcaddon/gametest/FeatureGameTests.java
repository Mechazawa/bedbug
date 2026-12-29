package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformWorldgen;
import at.ioexception.mcaddon.registry.AddonEntities;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The test pack's features, each placed with `/bedrock place feature` and read back block by block.
 *
 * Every feature here places a gold block, or a carved pumpkin or a flower, into an empty structure,
 * so whatever gold stands in the structure afterwards is what the feature placed.
 */
public final class FeatureGameTests {

    /**
     * `tp:mark_grid` walks a fixed grid of two by three cells for three iterations, evaluating z
     * before x, so it fills the first column of three along z and leaves the second empty.
     * `tp:mark_spread` scatters over a uniform extent of 2 to 5, which leaves 5 out, at a height
     * worked out from the x it already chose.
     */
    @GameTest()
    public void aScatterSpreadsOverItsExtentInTheOrderItEvaluates(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos grid = helper.absolutePos(new BlockPos(0, 1, 0));
        List<String> heard = place(helper, "tp:mark_grid", grid);
        for (int z = 0; z < 3; z++) {
            helper.assertTrue(gold(helper, grid.offset(0, 0, z)), "the grid left x 0, z " + z + " empty: " + heard);
            helper.assertFalse(gold(helper, grid.offset(1, 0, z)), "the grid stepped x before z at z " + z);
        }

        BlockPos spread = helper.absolutePos(new BlockPos(0, 4, 0));
        heard = place(helper, "tp:mark_spread", spread);
        int found = 0;
        for (BlockPos at : BlockPos.betweenClosed(spread, spread.offset(7, 3, 7))) {
            if (!gold(helper, at)) continue;
            found++;
            BlockPos offset = at.subtract(spread);
            helper.assertTrue(offset.getX() >= 2 && offset.getX() <= 4 && offset.getZ() >= 2 && offset.getZ() <= 4,
                "the spread placed outside its extent at " + offset.toShortString());
            helper.assertTrue(offset.getY() == Math.abs(at.getX()) % 2,
                "the spread's height did not read the x it chose at " + offset.toShortString());
        }
        helper.assertTrue(found > 0, "the spread placed nothing: " + heard);
        helper.succeed();
    }

    /**
     * `tp:mark_by_biome` places one mark a row for each of four biome tag questions its biome answers
     * yes: `desert` alone, `swamp` or `desert`, both `desert` and `warm`, and `desert` asked at its
     * own position. A desert answers all four, a swamp the second alone and plains none.
     */
    @GameTest()
    public void aScatterCountsItsIterationsFromTheBiomesTags(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = helper.absolutePos(new BlockPos(0, 1, 0));
        net.minecraft.server.MinecraftServer server = helper.getLevel().getServer();
        for (Map.Entry<String, Integer> biome : Map.of("minecraft:desert", 4, "minecraft:swamp", 1,
            "minecraft:plains", 0).entrySet()) {
            // The biome a position reads is taken from a cell up to one cell away, so the fill reaches
            // a cell past the row on every side.
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "fillbiome "
                + (origin.getX() - 4) + " " + (origin.getY() - 4) + " " + (origin.getZ() - 4) + " "
                + (origin.getX() + 11) + " " + (origin.getY() + 4) + " " + (origin.getZ() + 4) + " " + biome.getKey());
            BedrockCommandGameTests.typed(helper, "fill " + origin.getX() + " " + origin.getY() + " "
                + origin.getZ() + " " + (origin.getX() + 7) + " " + origin.getY() + " " + origin.getZ() + " air");
            List<String> heard = place(helper, "tp:mark_by_biome", origin);

            int found = 0;
            for (int x = 0; x < 8; x++) {
                if (gold(helper, origin.offset(x, 0, 0))) found++;
            }
            helper.assertTrue(found == biome.getValue(), "in " + biome.getKey() + " the scatter placed " + found
                + " marks where its biome tags allow " + biome.getValue() + ": " + heard);
        }
        helper.succeed();
    }

    /** `tp:mark_grids` places `tp:mark_grid` twice, four blocks apart, and each draws its own column. */
    @GameTest()
    public void aScatterPlacesAnotherScatter(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = helper.absolutePos(new BlockPos(0, 1, 0));
        List<String> heard = place(helper, "tp:mark_grids", origin);
        for (int x : List.of(0, 4)) {
            for (int z = 0; z < 3; z++) {
                helper.assertTrue(gold(helper, origin.offset(x, 0, z)),
                    "the inner scatter left x " + x + ", z " + z + " empty: " + heard);
                helper.assertFalse(gold(helper, origin.offset(x + 1, 0, z)),
                    "the inner scatter filled x " + (x + 1) + ", z " + z);
            }
        }
        helper.succeed();
    }

    /**
     * Three aggregates of a mark one block east, a flower that fails in the air and a mark two blocks
     * east.
     * With no early out both marks stand; stopping at the first failure leaves only the first; and
     * stopping at the first success, after the failing one, leaves only the one block east.
     */
    @GameTest()
    public void anAggregateStopsWhereItsEarlyOutSays(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos all = helper.absolutePos(new BlockPos(0, 3, 0));
        List<String> heard = place(helper, "tp:marks_all", all);
        helper.assertTrue(gold(helper, all.east()) && gold(helper, all.east(2)),
            "an aggregate with no early out skipped a feature: " + heard);

        BlockPos failure = helper.absolutePos(new BlockPos(0, 3, 2));
        place(helper, "tp:marks_until_failure", failure);
        helper.assertTrue(gold(helper, failure.east()), "first_failure skipped the feature before the failure.");
        helper.assertFalse(gold(helper, failure.east(2)), "first_failure placed the feature after the failure.");

        BlockPos success = helper.absolutePos(new BlockPos(0, 3, 4));
        place(helper, "tp:marks_until_success", success);
        helper.assertTrue(gold(helper, success.east()), "first_success stopped at the failure.");
        helper.assertFalse(gold(helper, success.east(2)), "first_success placed the feature after the success.");
        helper.succeed();
    }

    /**
     * A single block goes only onto what `may_replace` lists, against what `may_attach_to` asks for,
     * away from what `may_not_attach_to` names and, under `enforce_survivability_rules`, where the
     * block can stay; `randomize_rotation` turns it.
     */
    @GameTest()
    public void aSingleBlockKeepsToWhereItMayGo(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos air = helper.absolutePos(new BlockPos(0, 1, 0));
        place(helper, "tp:mark_on_bedrock", air);
        helper.assertFalse(gold(helper, air), "may_replace let the block replace air.");
        BlockPos bedrock = helper.absolutePos(new BlockPos(1, 1, 0));
        helper.getLevel().setBlock(bedrock, Blocks.BEDROCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        List<String> heard = place(helper, "tp:mark_on_bedrock", bedrock);
        helper.assertTrue(gold(helper, bedrock), "may_replace kept the block off bedrock: " + heard);

        BlockPos open = helper.absolutePos(new BlockPos(3, 1, 0));
        place(helper, "tp:mark_under_stone", open);
        helper.assertFalse(gold(helper, open), "may_attach_to top let the block stand with nothing above it.");
        BlockPos covered = helper.absolutePos(new BlockPos(5, 1, 0));
        helper.getLevel().setBlock(covered.above(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        place(helper, "tp:mark_under_stone", covered);
        helper.assertTrue(gold(helper, covered), "may_attach_to top kept the block from under stone.");

        BlockPos oneSide = helper.absolutePos(new BlockPos(1, 1, 3));
        helper.getLevel().setBlock(oneSide.east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        place(helper, "tp:mark_between_stone", oneSide);
        helper.assertFalse(gold(helper, oneSide), "min_sides_must_attach 2 took one side.");
        BlockPos twoSides = helper.absolutePos(new BlockPos(5, 1, 3));
        helper.getLevel().setBlock(twoSides.east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        helper.getLevel().setBlock(twoSides.west(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        place(helper, "tp:mark_between_stone", twoSides);
        helper.assertTrue(gold(helper, twoSides), "min_sides_must_attach 2 refused two sides.");

        BlockPos nearIron = helper.absolutePos(new BlockPos(0, 3, 6));
        helper.getLevel().setBlock(nearIron.below(), Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        place(helper, "tp:mark_shy", nearIron);
        helper.assertFalse(gold(helper, nearIron), "may_not_attach_to let the block stand on iron.");
        BlockPos clear = helper.absolutePos(new BlockPos(3, 3, 6));
        place(helper, "tp:mark_shy", clear);
        helper.assertTrue(gold(helper, clear), "may_not_attach_to kept the block from clear air.");

        BlockPos onStone = helper.absolutePos(new BlockPos(0, 5, 0));
        helper.getLevel().setBlock(onStone.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        place(helper, "tp:glow_bloom", onStone);
        helper.assertTrue(helper.getLevel().getBlockState(onStone).isAir(),
            "enforce_survivability_rules let a flower stand on stone.");
        BlockPos onGrass = helper.absolutePos(new BlockPos(2, 5, 0));
        helper.getLevel().setBlock(onGrass.below(), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        heard = place(helper, "tp:glow_bloom", onGrass);
        helper.assertTrue(helper.getLevel().getBlockState(onGrass).is(Blocks.DANDELION)
            || helper.getLevel().getBlockState(onGrass).is(Blocks.POPPY), "no flower stands on grass: " + heard);

        Set<Direction> facings = new HashSet<>();
        for (int x = 0; x < 8; x++) {
            for (int z = 2; z < 6; z += 3) {
                BlockPos at = helper.absolutePos(new BlockPos(x, 6, z));
                place(helper, "tp:turned_pumpkin", at);
                if (helper.getLevel().getBlockState(at).is(Blocks.CARVED_PUMPKIN)) {
                    facings.add(helper.getLevel().getBlockState(at).getValue(BlockStateProperties.HORIZONTAL_FACING));
                }
            }
        }
        helper.assertTrue(facings.size() > 1, "randomize_rotation turned sixteen pumpkins only " + facings);
        helper.succeed();
    }

    /**
     * `tp:sequence_marks` lists a mark one block east, a flower that fails in the air and a mark two
     * blocks east. A sequence stops at the failure, so the first mark stands and the second does not.
     */
    @GameTest()
    public void aSequenceStopsAtItsFirstFailure(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = helper.absolutePos(new BlockPos(0, 3, 0));
        List<String> heard = place(helper, "tp:sequence_marks", origin);
        helper.assertTrue(gold(helper, origin.east()), "the sequence skipped its first feature: " + heard);
        helper.assertFalse(gold(helper, origin.east(2)), "the sequence went on past a failure.");
        helper.succeed();
    }

    /**
     * `tp:hanging_vine` grows four blocks down, gold with an iron head. Under a ceiling it hangs whole;
     * started inside stone it loses the step it skipped; and a block in its way ends it early, head
     * and all.
     */
    @GameTest()
    public void aGrowingPlantHangsItsColumnAndEndsInAHead(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos whole = helper.absolutePos(new BlockPos(1, 5, 1));
        List<String> heard = place(helper, "tp:hanging_vine", whole);
        for (int down = 0; down < 3; down++) {
            helper.assertTrue(gold(helper, whole.below(down)), "the vine has no body " + down + " down: " + heard);
        }
        helper.assertTrue(is(helper, whole.below(3), Blocks.IRON_BLOCK), "the vine has no head at its tip.");
        helper.assertTrue(is(helper, whole.below(4), Blocks.AIR), "the vine grew past its height.");

        BlockPos buried = helper.absolutePos(new BlockPos(3, 5, 3));
        set(helper, buried, Blocks.STONE);
        place(helper, "tp:hanging_vine", buried);
        helper.assertTrue(gold(helper, buried.below()) && gold(helper, buried.below(2))
            && is(helper, buried.below(3), Blocks.IRON_BLOCK) && is(helper, buried.below(4), Blocks.AIR),
            "a vine started in stone did not count the step it skipped.");

        BlockPos blocked = helper.absolutePos(new BlockPos(5, 5, 5));
        set(helper, blocked.below(2), Blocks.STONE);
        place(helper, "tp:hanging_vine", blocked);
        helper.assertTrue(gold(helper, blocked) && is(helper, blocked.below(), Blocks.IRON_BLOCK),
            "a vine stopped by a block did not end in a head.");
        helper.succeed();
    }

    /**
     * `tp:gold_geode` builds one shell round a point two blocks along each axis from where it is
     * placed: air at its heart, a gold lining, an iron middle and an obsidian crust.
     */
    @GameTest()
    public void aGeodeBuildsItsLayers(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = helper.absolutePos(new BlockPos(1, 3, 1));
        List<String> heard = place(helper, "tp:gold_geode", origin);
        Map<Block, Integer> counted = count(helper, origin.offset(-3, -3, -3), origin.offset(7, 7, 7));
        helper.assertTrue(counted.getOrDefault(Blocks.GOLD_BLOCK, 0) > 0, "the geode has no inner layer: " + heard);
        helper.assertTrue(counted.getOrDefault(Blocks.IRON_BLOCK, 0) > 0, "the geode has no middle layer.");
        helper.assertTrue(counted.getOrDefault(Blocks.OBSIDIAN, 0) > 0, "the geode has no outer layer.");
        helper.assertTrue(is(helper, origin.offset(2, 2, 2), Blocks.AIR), "the geode's heart is not its filler.");
        helper.succeed();
    }

    /** `tp:sculk_spill` spreads sculk over a stone floor from the air above it. */
    @GameTest()
    public void aSculkPatchSpreadsOverTheFloor(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = helper.absolutePos(new BlockPos(3, 2, 3));
        fill(helper, origin.offset(-3, -1, -3), origin.offset(3, -1, 3), Blocks.STONE);
        List<String> heard = place(helper, "tp:sculk_spill", origin);
        Map<Block, Integer> counted = count(helper, origin.offset(-3, -1, -3), origin.offset(3, 0, 3));
        helper.assertTrue(counted.getOrDefault(Blocks.SCULK, 0) > 0, "the patch spread no sculk: " + heard);
        helper.succeed();
    }

    /**
     * `tp:gold_fossil` sets a skull or a spine of bone down in the air, which it allows with all eight
     * corners empty; `tp:buried_fossil` allows none, so in the air it places nothing.
     */
    @GameTest()
    public void aFossilKeepsToTheCornersItAllowsEmpty(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = helper.absolutePos(new BlockPos(4, 2, 4));
        place(helper, "tp:buried_fossil", origin);
        helper.assertTrue(count(helper, origin.offset(-8, -1, -8), origin.offset(8, 10, 8))
            .getOrDefault(Blocks.BONE_BLOCK, 0) == 0, "a fossil allowing no empty corner stood in the air.");

        List<String> heard = place(helper, "tp:gold_fossil", origin);
        helper.assertTrue(count(helper, origin.offset(-8, -1, -8), origin.offset(8, 10, 8))
            .getOrDefault(Blocks.BONE_BLOCK, 0) > 0, "the fossil placed no bone: " + heard);
        helper.succeed();
    }

    /**
     * `tp:gold_patch`, of radius two with no extra edge columns, turns the five by five stone inside
     * its square to iron one block deep, marks each with gold, and leaves the edge columns alone.
     */
    @GameTest()
    public void aVegetationPatchLaysItsGroundAndGrowsOnIt(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = helper.absolutePos(new BlockPos(3, 3, 3));
        fill(helper, origin.offset(-3, -2, -3), origin.offset(3, -1, 3), Blocks.STONE);
        List<String> heard = place(helper, "tp:gold_patch", origin);
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                helper.assertTrue(is(helper, origin.offset(x, -1, z), Blocks.IRON_BLOCK),
                    "the patch left stone at " + x + ", " + z + ": " + heard);
                helper.assertTrue(is(helper, origin.offset(x, -2, z), Blocks.STONE), "the patch went two deep.");
                helper.assertTrue(gold(helper, origin.offset(x, 0, z)), "the patch grew nothing at " + x + ", " + z);
            }
        }
        helper.assertTrue(is(helper, origin.offset(3, -1, 0), Blocks.STONE), "the patch took an edge column.");
        helper.succeed();
    }

    /** `tp:floor_lichen` lies on stone, attached by its floor face, and not on iron. */
    @GameTest()
    public void aMultifaceBlockAttachesWhereItMay(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos onStone = helper.absolutePos(new BlockPos(1, 2, 1));
        set(helper, onStone.below(), Blocks.STONE);
        List<String> heard = place(helper, "tp:floor_lichen", onStone);
        helper.assertTrue(is(helper, onStone, Blocks.GLOW_LICHEN)
            && helper.getLevel().getBlockState(onStone).getValue(BlockStateProperties.DOWN),
            "no lichen lies on the stone floor: " + heard);

        BlockPos onIron = helper.absolutePos(new BlockPos(4, 2, 4));
        set(helper, onIron.below(), Blocks.IRON_BLOCK);
        place(helper, "tp:floor_lichen", onIron);
        helper.assertTrue(is(helper, onIron, Blocks.AIR), "lichen lay on a block can_place_on leaves out.");
        helper.succeed();
    }

    /**
     * `tp:striped_column` grows five blocks up from stone: a base, two middles, a frustum and a tip.
     * Under a ceiling three high it keeps its base, frustum and tip, and it grows from nothing but
     * stone.
     */
    @GameTest()
    public void aMultipartColumnStacksItsParts(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos tall = helper.absolutePos(new BlockPos(1, 2, 1));
        set(helper, tall.below(), Blocks.STONE);
        List<String> heard = place(helper, "tp:striped_column", tall);
        List<Block> expected = List.of(Blocks.EMERALD_BLOCK, Blocks.DIAMOND_BLOCK, Blocks.DIAMOND_BLOCK,
            Blocks.IRON_BLOCK, Blocks.GOLD_BLOCK);
        for (int up = 0; up < expected.size(); up++) {
            helper.assertTrue(is(helper, tall.above(up), expected.get(up)), "the column has no "
                + expected.get(up) + " " + up + " up: " + heard);
        }

        BlockPos low = helper.absolutePos(new BlockPos(4, 2, 4));
        set(helper, low.below(), Blocks.STONE);
        set(helper, low.above(3), Blocks.STONE);
        place(helper, "tp:striped_column", low);
        helper.assertTrue(is(helper, low, Blocks.EMERALD_BLOCK) && is(helper, low.above(), Blocks.IRON_BLOCK)
            && gold(helper, low.above(2)), "a column three high did not keep its base, frustum and tip.");

        BlockPos onIron = helper.absolutePos(new BlockPos(6, 2, 6));
        set(helper, onIron.below(), Blocks.IRON_BLOCK);
        place(helper, "tp:striped_column", onIron);
        helper.assertTrue(is(helper, onIron, Blocks.AIR), "the column grew from a block may_place_on leaves out.");
        helper.succeed();
    }

    /**
     * `tp:gold_blob` turns the stone within one block of where it is placed to gold wherever only the
     * face above may be open: the top layer and the layer under it of a block of stone, eighteen in all.
     */
    @GameTest()
    public void aPartiallyExposedBlobStaysInItsSurface(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = helper.absolutePos(new BlockPos(3, 3, 3));
        fill(helper, origin.offset(-2, -2, -2), origin.offset(2, 0, 2), Blocks.STONE);
        List<String> heard = place(helper, "tp:gold_blob", origin);
        int found = count(helper, origin.offset(-2, -2, -2), origin.offset(2, 1, 2)).getOrDefault(Blocks.GOLD_BLOCK, 0);
        helper.assertTrue(found == 18, "the blob placed " + found + " blocks where 18 are embedded: " + heard);
        helper.assertTrue(is(helper, origin.offset(0, -2, 0), Blocks.STONE), "the blob reached past its radius.");
        helper.succeed();
    }

    /**
     * `tp:desert_or_not` places a mark one block east where its position is a desert, and otherwise
     * falls through to the entry with no condition, a mark two blocks east.
     */
    @GameTest()
    public void aConditionalListPlacesTheFirstEntryThatHolds(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos origin = helper.absolutePos(new BlockPos(0, 2, 0));
        net.minecraft.server.MinecraftServer server = helper.getLevel().getServer();
        for (String biome : List.of("minecraft:desert", "minecraft:plains")) {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "fillbiome "
                + (origin.getX() - 4) + " " + (origin.getY() - 4) + " " + (origin.getZ() - 4) + " "
                + (origin.getX() + 7) + " " + (origin.getY() + 4) + " " + (origin.getZ() + 4) + " " + biome);
            fill(helper, origin, origin.east(3), Blocks.AIR);
            List<String> heard = place(helper, "tp:desert_or_not", origin);
            boolean desert = biome.equals("minecraft:desert");
            helper.assertTrue(gold(helper, origin.east()) == desert && gold(helper, origin.east(2)) != desert,
                "in " + biome + " the list did not place the first entry that holds: " + heard);
        }
        helper.succeed();
    }

    /**
     * Two searches along x over five positions for a mark that needs stone above it, with stone over
     * the second and the fourth. Needing two, the search finds both and marks both; needing three, it
     * marks neither.
     */
    @GameTest()
    public void aSearchPlacesOnlyOnceItFindsEnough(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos two = helper.absolutePos(new BlockPos(0, 2, 1));
        BlockPos three = helper.absolutePos(new BlockPos(0, 2, 4));
        for (BlockPos row : List.of(two, three)) {
            set(helper, row.offset(1, 1, 0), Blocks.STONE);
            set(helper, row.offset(3, 1, 0), Blocks.STONE);
        }
        List<String> heard = place(helper, "tp:search_under_stone_2", two);
        for (int x = 0; x < 5; x++) {
            helper.assertTrue(gold(helper, two.east(x)) == (x == 1 || x == 3),
                "the search needing two left x " + x + " wrong: " + heard);
        }
        place(helper, "tp:search_under_stone_3", three);
        for (int x = 0; x < 5; x++) {
            helper.assertFalse(gold(helper, three.east(x)), "the search needing three placed at x " + x);
        }
        helper.succeed();
    }

    /**
     * `tp:scan_iron` places a mark on the surface of every column of the chunk, which takes only on top
     * of iron. An iron block laid on top of one column is the one place it lands.
     */
    @GameTest()
    public void aSurfaceScanPlacesOnEveryColumnOfTheChunk(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos column = helper.absolutePos(new BlockPos(2, 1, 2));
        int top = helper.getLevel().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,
            column.getX(), column.getZ());
        BlockPos iron = new BlockPos(column.getX(), top, column.getZ());
        set(helper, iron, Blocks.IRON_BLOCK);
        List<String> heard = place(helper, "tp:scan_iron", column);
        boolean landed = gold(helper, iron.above());
        set(helper, iron.above(), Blocks.AIR);
        set(helper, iron, Blocks.AIR);
        helper.assertTrue(landed, "the scan placed nothing on the iron at the top of the column: " + heard);
        helper.succeed();
    }

    /**
     * `tp:mark_near_wall` places a mark only where some column within two blocks rises at least three
     * above it and none drops more than one below it. A bare floor has no wall, a pillar two blocks
     * off is one, and a hole beside the mark is too deep a drop.
     */
    @GameTest()
    public void aHeightDifferenceFilterAsksTheColumnsAroundIt(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos middle = helper.absolutePos(new BlockPos(3, 1, 3));
        int top = 0;
        for (BlockPos column : BlockPos.betweenClosed(middle.offset(-2, 0, -2), middle.offset(2, 0, 2))) {
            top = Math.max(top, helper.getLevel().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                column.getX(), column.getZ()));
        }
        BlockPos floor = middle.atY(top + 2);
        BlockPos at = floor.above();
        fill(helper, floor.offset(-2, 0, -2), floor.offset(2, 0, 2), Blocks.STONE);

        List<String> heard = filtered(helper, at);
        boolean bare = gold(helper, at);
        fill(helper, at.east(2), at.east(2).above(2), Blocks.STONE);
        boolean walled = gold(helper, filteredAgain(helper, at));
        set(helper, floor.west(), Blocks.AIR);
        boolean holed = gold(helper, filteredAgain(helper, at));

        fill(helper, floor.offset(-2, 0, -2), floor.offset(2, 3, 2), Blocks.AIR);
        helper.assertFalse(bare, "the filter placed on a bare floor with no wall: " + heard);
        helper.assertTrue(walled, "the filter placed nothing beside a wall three high: " + heard);
        helper.assertFalse(holed, "the filter placed beside a hole deeper than it allows: " + heard);
        helper.succeed();
    }

    private static List<String> filtered(GameTestHelper helper, BlockPos at) {
        return BedrockCommandGameTests.typed(helper,
            "place featurerule tp:mark_near_wall " + at.getX() + " " + at.getY() + " " + at.getZ());
    }

    private static BlockPos filteredAgain(GameTestHelper helper, BlockPos at) {
        set(helper, at, Blocks.AIR);
        filtered(helper, at);
        return at;
    }

    /**
     * Each cave carver carves the chunk it is placed in, far from every other test: `tp:carve_gold`
     * fills stone with gold under its height limit and leaves an obsidian layer whole,
     * `tp:carve_flooded` floods the stone layers it crosses and glazes the air layers between them,
     * and `tp:carve_magma` turns netherrack to magma and leaves sandstone alone.
     */
    @GameTest(maxTicks = 200)
    public void aCaveCarverCarvesItsChunkWithWhatItFillsWith(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        BlockPos corner = new BlockPos((helper.absolutePos(BlockPos.ZERO).getX() >> 4 << 4) + 6144, -60,
            helper.absolutePos(BlockPos.ZERO).getZ() >> 4 << 4);
        layers(helper, corner, y -> y == -40 ? Blocks.OBSIDIAN : Blocks.STONE);
        List<String> heard = carve(helper, "tp:carve_gold", corner);
        Map<Block, Integer> carved = count(helper, corner, corner.offset(15, 36, 15));
        Map<Block, Integer> above = count(helper, corner.atY(-23), corner.offset(15, 0, 15).atY(-21));
        helper.assertTrue(carved.getOrDefault(Blocks.GOLD_BLOCK, 0) > 0, "the cave carved no gold: " + heard);
        helper.assertTrue(count(helper, corner.atY(-40), corner.offset(15, 0, 15).atY(-40))
            .getOrDefault(Blocks.OBSIDIAN, 0) == 256, "the cave carved obsidian.");
        helper.assertFalse(above.containsKey(Blocks.GOLD_BLOCK), "the cave carved over its height limit.");

        BlockPos flooded = corner.offset(32, 0, 0);
        layers(helper, flooded, y -> y % 2 == 0 ? Blocks.STONE : Blocks.AIR);
        heard = carve(helper, "tp:carve_flooded", flooded);
        carved = count(helper, flooded, flooded.offset(15, 35, 15));
        helper.assertTrue(carved.getOrDefault(Blocks.WATER, 0) > 0, "the underwater cave flooded no stone: " + heard);
        helper.assertTrue(carved.getOrDefault(Blocks.GLASS, 0) > 0, "the underwater cave glazed no air: " + heard);

        BlockPos magma = corner.offset(64, 0, 0);
        layers(helper, magma, y -> y % 2 == 0 ? Blocks.NETHERRACK : Blocks.SANDSTONE);
        heard = carve(helper, "tp:carve_magma", magma);
        carved = count(helper, magma, magma.offset(15, 35, 15));
        helper.assertTrue(carved.getOrDefault(Blocks.MAGMA_BLOCK, 0) > 0, "the nether cave left no magma: " + heard);
        helper.assertTrue(carved.getOrDefault(Blocks.SANDSTONE, 0) == 18 * 256, "the nether cave carved sandstone.");
        helper.succeed();
    }

    /** A carver is placed by a rule in the pregeneration pass, and a rule in any other pass is dropped. */
    @GameTest()
    public void aCarverRuleTakesOnlyThePregenerationPass(GameTestHelper helper) {
        if (noPack()) {
            helper.succeed();
            return;
        }

        helper.assertTrue(PlatformWorldgen.placedFeature(helper.getLevel(), Platform.id("tp", "carve_rule")) != null,
            "the pregeneration rule placing a carver was not written.");
        helper.assertTrue(
            PlatformWorldgen.placedFeature(helper.getLevel(), Platform.id("tp", "carve_rule_late")) == null,
            "the surface rule placing a carver was written.");
        helper.succeed();
    }

    /** Fills the chunk from the corner up to 43 blocks over it, one block to a layer. */
    private static void layers(GameTestHelper helper, BlockPos corner,
        java.util.function.IntFunction<Block> layer) {
        for (BlockPos at : BlockPos.betweenClosed(corner, corner.offset(15, 43, 15))) {
            helper.getLevel().setBlock(at, layer.apply(at.getY()).defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static List<String> carve(GameTestHelper helper, String carver, BlockPos at) {
        return BedrockCommandGameTests.typed(helper,
            "place featurerule " + carver + " " + at.getX() + " " + at.getY() + " " + at.getZ());
    }

    private static boolean is(GameTestHelper helper, BlockPos at, Block block) {
        return helper.getLevel().getBlockState(at).is(block);
    }

    private static void set(GameTestHelper helper, BlockPos at, Block block) {
        helper.getLevel().setBlock(at, block.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static void fill(GameTestHelper helper, BlockPos from, BlockPos to, Block block) {
        BlockPos.betweenClosed(from, to).forEach(at -> set(helper, at, block));
    }

    private static Map<Block, Integer> count(GameTestHelper helper, BlockPos from, BlockPos to) {
        Map<Block, Integer> counted = new java.util.HashMap<>();
        BlockPos.betweenClosed(from, to).forEach(at ->
            counted.merge(helper.getLevel().getBlockState(at).getBlock(), 1, Integer::sum));
        return counted;
    }

    private static boolean noPack() {
        return AddonEntities.typeOf("tp:ember") == null || !PlatformWorldgen.convertsWorldgen();
    }

    private static List<String> place(GameTestHelper helper, String feature, BlockPos at) {
        return BedrockCommandGameTests.typed(helper,
            "place feature " + feature + " " + at.getX() + " " + at.getY() + " " + at.getZ());
    }

    private static boolean gold(GameTestHelper helper, BlockPos at) {
        return helper.getLevel().getBlockState(at).is(Blocks.GOLD_BLOCK);
    }
}
