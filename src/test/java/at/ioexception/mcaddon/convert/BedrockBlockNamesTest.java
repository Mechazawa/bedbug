package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.properties.WallSide;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which Java block state a Bedrock block id and its states name, and the way back.
 *
 * Bedrock spells as an id of its own what Java holds in a property, and picks a member of a family
 * by a state Java has no property for, so the answer is a state rather than a name.
 */
class BedrockBlockNamesTest {
    private final List<String> reported = new ArrayList<>();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @ParameterizedTest
    @CsvSource({
        "minecraft:golden_rail, minecraft:powered_rail",
        "minecraft:lit_pumpkin, minecraft:jack_o_lantern",
        "minecraft:grass_path, minecraft:dirt_path",
        "minecraft:snow, minecraft:snow_block",
        "minecraft:snow_layer, minecraft:snow",
        "minecraft:stone_stairs, minecraft:cobblestone_stairs",
        "minecraft:darkoak_standing_sign, minecraft:dark_oak_sign",
        "minecraft:spruce_standing_sign, minecraft:spruce_sign",
        "minecraft:wall_sign, minecraft:oak_wall_sign",
        "minecraft:trip_wire, minecraft:tripwire",
        "minecraft:grass, minecraft:grass_block",
        "minecraft:stone, minecraft:stone",
    })
    void namesTheJavaBlock(String bedrock, String java) {
        assertEquals(java, BedrockBlockNames.java(bedrock));
    }

    @Test
    void picksAFamilyMemberByItsState() {
        assertEquals(block("red_wool"), state("minecraft:wool", Map.of("color", "red")));
        assertEquals(block("light_gray_stained_glass"),
            state("minecraft:stained_glass", Map.of("color", "silver")));
        assertEquals(Blocks.SPRUCE_LOG.defaultBlockState().setValue(BlockStateProperties.AXIS,
            net.minecraft.core.Direction.Axis.X),
            state("minecraft:log", Map.of("old_log_type", "spruce", "pillar_axis", "x")));
        assertEquals(Blocks.STRIPPED_BIRCH_WOOD.defaultBlockState(),
            state("minecraft:wood", Map.of("wood_type", "birch", "stripped_bit", true)));
        assertTrue(reported.isEmpty(), reported.toString());
    }

    @Test
    void picksAFamilyMemberByItsDataValue() {
        assertEquals(block("lime_wool"),
            resolved("wool", 5).state());
        assertEquals(Blocks.GRANITE.defaultBlockState(),
            resolved("minecraft:stone", 1).state());
    }

    @Test
    void setsTheStateABedrockIdStandsFor() {
        assertEquals(Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.LIT, true),
            state("minecraft:lit_furnace", Map.of()));
        assertEquals(Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE),
            state("minecraft:oak_double_slab", Map.of()));
        assertEquals(Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE),
            state("minecraft:normal_stone_double_slab", Map.of()));
        assertEquals(block("waxed_exposed_cut_copper_slab")
                .setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE),
            state("minecraft:waxed_exposed_double_cut_copper_slab", Map.of()));
        assertEquals(Blocks.LIGHT.defaultBlockState().setValue(BlockStateProperties.LEVEL, 7),
            state("minecraft:light_block_7", Map.of()));
        assertEquals(Blocks.REPEATER.defaultBlockState().setValue(BlockStateProperties.POWERED, true)
                .setValue(BlockStateProperties.HORIZONTAL_FACING, net.minecraft.core.Direction.NORTH),
            state("minecraft:powered_repeater", Map.of("direction", 2)));
    }

    /** A command testing for a block may ask only about what the pack named, or it matches less. */
    @Test
    void writesOnlyTheStatedPropertiesForACommand() {
        assertEquals("minecraft:powered_rail",
            resolved("golden_rail", Map.of()).command());
        assertEquals("minecraft:furnace[lit=true,facing=south]",
            resolved("lit_furnace", Map.of("facing_direction", 3)).command());
        assertEquals("minecraft:red_wool",
            resolved("wool", Map.of("color", "red")).command());
    }

    @Test
    void placesATorchOnTheWallItsFacingNames() {
        assertEquals(Blocks.TORCH.defaultBlockState(),
            state("minecraft:torch", Map.of("torch_facing_direction", "top")));
        assertEquals(Blocks.SOUL_WALL_TORCH.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST),
            state("minecraft:soul_torch", Map.of("torch_facing_direction", "west")));
        assertEquals(List.of(), reported);
    }

    @Test
    void reportsAStateNoPropertyAnswers() {
        assertEquals(Blocks.STONE.defaultBlockState(), state("minecraft:stone", Map.of("no_such_state", 1)));
        assertEquals(List.of("block state minecraft:stone[no_such_state]"), reported);
    }

    @Test
    void answersNothingForABlockJavaLacks() {
        assertNull(BedrockBlockNames.java("minecraft:allow"));
        assertNull(resolved("minecraft:element_1", Map.of()));
        assertTrue(BedrockBlockNames.bedrockOnly("minecraft:element_1"));
        assertTrue(BedrockBlockNames.bedrockOnly("minecraft:hard_red_stained_glass_pane"));
    }

    /** The frozen content 26.4 ships is Bedrock's own on every version whose registry lacks it. */
    @ParameterizedTest
    @CsvSource({"snow_bricks", "polished_calcite_brick_wall", "calcite_double_slab", "packed_ice_bricks",
        "brittle_ice", "icicle", "chiseled_soulshale"})
    void namesAFrozenBlockBedrocksOwnUntilJavaShipsIt(String name) {
        String java = name.replace("double_slab", "slab");
        assertEquals(!BuiltInRegistries.BLOCK.containsKey(Platform.id("minecraft", java)),
            BedrockBlockNames.bedrockOnly("minecraft:" + name));
    }

    /** The border block is the mod's own, and its item and its block are reported under Bedrock's id. */
    @Test
    void namesTheBorderBlockThisModBuilds() {
        assertEquals("mcaddon:border_block", BedrockBlockNames.java("minecraft:border_block"));
        assertEquals("mcaddon:border_block", BedrockItemNames.java("minecraft:border_block"));
        assertEquals("minecraft:border_block", BedrockItemNames.bedrock("mcaddon:border_block"));
    }

    @Test
    void readsAWallsPostAndSides() {
        BlockState wall = state("minecraft:cobblestone_wall",
            Map.of("wall_post_bit", 0, "wall_connection_type_east", "short", "wall_connection_type_north", "tall"));
        assertEquals(Boolean.FALSE, wall.getValue(BlockStateProperties.UP));
        assertEquals(WallSide.LOW, wall.getValue(BlockStateProperties.EAST_WALL));
        assertEquals(WallSide.TALL, wall.getValue(BlockStateProperties.NORTH_WALL));
        assertEquals(List.of(), reported);
    }

    @ParameterizedTest
    @CsvSource({
        "minecraft:powered_rail, minecraft:golden_rail",
        "minecraft:jack_o_lantern, minecraft:lit_pumpkin",
        "minecraft:snow, minecraft:snow_layer",
        "minecraft:snow_block, minecraft:snow",
        "minecraft:wall_torch, minecraft:torch",
        "minecraft:oak_sign, minecraft:standing_sign",
        "minecraft:dark_oak_wall_sign, minecraft:darkoak_wall_sign",
        "minecraft:birch_sign, minecraft:birch_standing_sign",
        "minecraft:red_wall_banner, minecraft:wall_banner",
        "minecraft:potted_poppy, minecraft:flower_pot",
        "minecraft:repeater, minecraft:unpowered_repeater",
        "minecraft:stone, minecraft:stone",
    })
    void reportsAJavaBlockUnderBedrocksName(String java, String bedrock) {
        assertEquals(bedrock, BedrockBlockNames.bedrock(java));
    }

    @Test
    void reportsAStateUnderTheIdBedrockGivesIt() {
        assertEquals("minecraft:lit_furnace",
            BedrockBlockNames.bedrock(Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.LIT, true)));
        assertEquals("minecraft:normal_stone_double_slab", BedrockBlockNames.bedrock(
            Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE)));
        assertEquals("minecraft:waxed_double_cut_copper_slab", BedrockBlockNames.bedrock(
            block("waxed_cut_copper_slab").setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE)));
        assertEquals("minecraft:light_block_15", BedrockBlockNames.bedrock(Blocks.LIGHT.defaultBlockState()));
    }

    /** Every block the game has reads back as itself through the name it is reported under. */
    @Test
    void readsBackWhatItReports() {
        List<String> lost = new ArrayList<>();
        for (net.minecraft.world.level.block.Block block : BuiltInRegistries.BLOCK) {
            BlockState state = block.defaultBlockState();
            String bedrock = BedrockBlockNames.bedrock(state);
            BedrockBlockNames.Resolved back = resolved(bedrock, Map.of());
            if (back == null || back.state().getBlock() != block && !splitByBedrock(block)) {
                lost.add(BuiltInRegistries.BLOCK.getKey(block) + " -> " + bedrock);
            }
        }
        assertTrue(lost.isEmpty(), lost.toString());
    }

    /** The Java blocks Bedrock keeps as one id with another: wall forms, colours, pots and plants. */
    private static boolean splitByBedrock(net.minecraft.world.level.block.Block block) {
        String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
        return name.contains("wall_") || name.endsWith("_banner") || name.endsWith("_bed")
            || name.startsWith("potted_") || name.startsWith("attached_") || name.endsWith("_plant")
            || name.endsWith("cauldron") || name.endsWith("_air") || name.equals("tall_seagrass")
            || name.equals("big_dripleaf_stem");
    }

    private static BlockState block(String java) {
        return BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.parse("minecraft:" + java))
            .defaultBlockState();
    }

    private BlockState state(String bedrock, Map<String, ?> states) {
        BedrockBlockNames.Resolved resolved = resolved(bedrock, states);
        return resolved == null ? null : resolved.state();
    }

    private BedrockBlockNames.Resolved resolved(String bedrock, Map<String, ?> states) {
        return kept(BedrockBlockNames.state(bedrock, states));
    }

    private BedrockBlockNames.Resolved resolved(String bedrock, int data) {
        return kept(BedrockBlockNames.state(bedrock, data));
    }

    /** Keeps what a resolution could not read, so a test can ask that nothing was left unread. */
    private BedrockBlockNames.Resolved kept(BedrockBlockNames.Resolved resolved) {
        if (resolved != null) reported.addAll(resolved.unread());
        return resolved;
    }
}
