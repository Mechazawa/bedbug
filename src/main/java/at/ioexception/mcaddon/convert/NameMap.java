package at.ioexception.mcaddon.convert;

import java.util.Map;

/**
 * What the two editions call the same vanilla thing, where most names match and a table lists the
 * ones that differ.
 *
 * A name is read written as `x` or `minecraft:x` and answered as a whole id. An id under any other
 * namespace belongs to an add-on and comes back as written, because only the game's own names differ
 * between the editions.
 */
public record NameMap(Map<String, String> toJava, Map<String, String> toBedrock) {
    /**
     * Status effects. Bedrock's fatal poison is Java's poison, which Java never makes lethal, so the
     * way back reports poison under its own name.
     */
    public static final NameMap EFFECTS = new NameMap(
        Map.of("village_hero", "hero_of_the_village", "fatal_poison", "poison"),
        Map.of("hero_of_the_village", "village_hero"));

    /**
     * Biomes. A Bedrock biome the game no longer generates, such as a `_hills` variant, has no Java
     * name and resolves to nothing in Java's registry.
     */
    public static final NameMap BIOMES = new NameMap(Map.ofEntries(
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
        Map.entry("soulsand_valley", "soul_sand_valley")), Map.of());

    public String java(String bedrock) {
        return renamed(bedrock, toJava);
    }

    public String bedrock(String java) {
        return renamed(java, toBedrock);
    }

    private static String renamed(String written, Map<String, String> table) {
        String path = Names.vanilla(written);
        return path == null ? written : "minecraft:" + table.getOrDefault(path, path);
    }
}
