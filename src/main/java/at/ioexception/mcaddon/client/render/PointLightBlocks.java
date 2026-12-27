package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.LocalLighting;
import at.ioexception.mcaddon.registry.AddonBlocks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Which blocks the Bedbug Vibrant pack draws as point lights, in what colour, as the lines of its
 * `block.properties` and the colours `point_lights.glsl` reads by their index.
 *
 * With no pack stating a `local_lighting.json`, the point lights are the blocks Mojang's lighting
 * customisation page names, in the colours it gives. A pack's {@link LocalLighting} entry for a block
 * replaces that: a `point_light` makes the block one in its colour, a `static_light` makes it none.
 *
 * @param properties the `block.properties` lines naming every point light block and every add-on block
 * @param colours    each index's colour as `0xRRGGBB`, index 0 standing for none
 */
public record PointLightBlocks(String properties, int[] colours) {
    /** A block of the game's that is a point light: this and its colour's index, `GAME_POINT_LIGHT` in common.glsl. */
    static final int GAME_POINT_LIGHT = 10100;
    /** An add-on block that is a point light, `ADDON_POINT_LIGHT` in common.glsl. */
    static final int ADDON_POINT_LIGHT = 10300;
    /** The colours `pointLightColours` holds, `POINT_LIGHT_COLOURS` in common.glsl; index 0 is none. */
    static final int COLOURS = 64;

    private static final List<String> CANDLES = Stream.of("", "white_", "orange_", "magenta_", "light_blue_",
        "yellow_", "lime_", "pink_", "gray_", "light_gray_", "cyan_", "purple_", "blue_", "brown_", "green_", "red_",
        "black_").flatMap(dye -> Stream.of(dye + "candle", dye + "candle_cake")).toList();
    private static final List<String> COPPER = Stream.of("", "exposed_", "weathered_", "oxidized_")
        .flatMap(age -> Stream.of(age + "copper_lantern", "waxed_" + age + "copper_lantern")).toList();

    /** Mojang's lighting customisation page's point lights, by Java block id, and their colours. */
    private static final Map<String, Integer> MOJANGS = Stream.of(
        Stream.concat(Stream.of("torch", "wall_torch"), CANDLES.stream()).map(name -> Map.entry(name, 0xEFE39D)),
        Stream.of("redstone_torch", "redstone_wall_torch").map(name -> Map.entry(name, 0xFF0000)),
        Stream.of("end_rod", "sea_pickle").map(name -> Map.entry(name, 0xFFFFFF)),
        Stream.of("lantern").map(name -> Map.entry(name, 0xCE8133)),
        Stream.of("soul_lantern", "soul_torch", "soul_wall_torch").map(name -> Map.entry(name, 0x00FFFF)),
        Stream.concat(Stream.of("copper_torch", "copper_wall_torch"), COPPER.stream())
            .map(name -> Map.entry(name, 0xB8EF8D)))
        .flatMap(entries -> entries).collect(Collectors.toMap(entry -> "minecraft:" + entry.getKey(),
            Map.Entry::getValue));

    /** The point light blocks and the add-on blocks for the active packs' `lighting`. */
    public static PointLightBlocks of(LocalLighting lighting) {
        Set<Block> addons = Set.copyOf(AddonBlocks.all().values());
        Map<String, LocalLighting.Light> named = new HashMap<>();
        lighting.blocks().forEach((bedrock, light) -> named.put(AddonBlocks.identifierOf(bedrock), light));
        Map<String, Integer> colourOf = new TreeMap<>();
        BuiltInRegistries.BLOCK.forEach(block -> {
            String java = BuiltInRegistries.BLOCK.getKey(block).toString();
            LocalLighting.Light stated = named.get(AddonBlocks.identifierOf(block.defaultBlockState()));
            Integer colour = stated == null ? MOJANGS.get(java) : stated.point() ? stated.colour() : null;
            if (colour != null) colourOf.put(java, colour);
        });
        List<Integer> distinct = colourOf.values().stream().distinct().sorted().toList();
        if (distinct.size() >= COLOURS) {
            McAddon.LOGGER.warn("The add-ons name {} point light colours, and the {} draws the first {}.",
                distinct.size(), VibrantPack.NAME, COLOURS - 1);
        }
        int[] colours = new int[COLOURS];
        Map<Integer, Integer> indexOf = new HashMap<>();
        for (int i = 0; i < Math.min(distinct.size(), COLOURS - 1); i++) {
            colours[i + 1] = distinct.get(i);
            indexOf.put(distinct.get(i), i + 1);
        }

        Map<Integer, List<String>> byId = new TreeMap<>();
        BuiltInRegistries.BLOCK.forEach(block -> {
            String java = BuiltInRegistries.BLOCK.getKey(block).toString();
            Integer index = colourOf.containsKey(java) ? indexOf.get(colourOf.get(java)) : null;
            boolean addon = addons.contains(block);
            if (index == null && !addon) return;
            int id = index == null ? VibrantPack.ADDON_BLOCK : (addon ? ADDON_POINT_LIGHT : GAME_POINT_LIGHT) + index;
            byId.computeIfAbsent(id, ignored -> new ArrayList<>()).add(java);
        });
        String properties = byId.entrySet().stream()
            .map(entry -> "block." + entry.getKey() + " = " + entry.getValue().stream().sorted()
                .collect(Collectors.joining(" ")) + "\n")
            .collect(Collectors.joining());
        return new PointLightBlocks(properties, colours);
    }
}
