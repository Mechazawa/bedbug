package at.ioexception.mcaddon.convert;

import java.util.Map;

/**
 * What the two editions call the same vanilla biome, as paths without a namespace. Most match, so
 * only the ones that differ are listed. A Bedrock biome the game no longer generates, such as a
 * `_hills` variant, has no Java name and resolves to nothing in Java's registry.
 */
public final class BedrockBiomeNames {
    private static final Map<String, String> TO_JAVA = Map.ofEntries(
        Map.entry("birch_forest_mutated", "old_growth_birch_forest"),
        Map.entry("cold_beach", "snowy_beach"),
        Map.entry("cold_taiga", "snowy_taiga"),
        Map.entry("extreme_hills", "windswept_hills"),
        Map.entry("extreme_hills_mutated", "windswept_gravelly_hills"),
        Map.entry("extreme_hills_plus_trees", "windswept_forest"),
        Map.entry("ice_plains", "snowy_plains"),
        Map.entry("ice_plains_spikes", "ice_spikes"),
        Map.entry("jungle_edge", "sparse_jungle"),
        Map.entry("mega_taiga", "old_growth_pine_taiga"),
        Map.entry("redwood_taiga_mutated", "old_growth_spruce_taiga"),
        Map.entry("mesa", "badlands"),
        Map.entry("mesa_bryce", "eroded_badlands"),
        Map.entry("mesa_plateau_stone", "wooded_badlands"),
        Map.entry("mushroom_island", "mushroom_fields"),
        Map.entry("roofed_forest", "dark_forest"),
        Map.entry("savanna_mutated", "windswept_savanna"),
        Map.entry("stone_beach", "stony_shore"),
        Map.entry("swampland", "swamp"),
        Map.entry("hell", "nether_wastes"),
        Map.entry("soulsand_valley", "soul_sand_valley"));

    private BedrockBiomeNames() {
    }

    public static String toJava(String path) {
        return TO_JAVA.getOrDefault(path, path);
    }
}
