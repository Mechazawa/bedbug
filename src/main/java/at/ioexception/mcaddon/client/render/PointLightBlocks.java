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
 * Which blocks the Bedbug Vibrant pack draws as point lights, which take a colour for their static block
 * light, and in what colour, as the lines of its `block.properties` and the colours `point_lights.glsl`
 * reads by their index.
 *
 * Where no pack's `local_lighting.json` names a block, the point lights are Bedbug's own list: the torches,
 * lanterns and end rod of Mojang's lighting customisation page, in the colours it gives, and every static
 * block light is Bedrock's warm curve. Bedrock itself makes no point light without a pack's file
 * (FINDINGS-RE 119). The page's candles and sea pickles are left out: the light of a block of several
 * washes out what stands beside it. A pack's {@link LocalLighting} entry for a block replaces that: a
 * `point_light` makes the block one in its colour, a `static_light` makes it none, and either way its
 * static block light takes the colour (FINDINGS-RE 118.4).
 *
 * @param properties the `block.properties` lines naming every block a lighting file decides and every add-on block
 * @param colours    each index's colour as `0xRRGGBB`, index 0 standing for none
 * @param named      whether a lighting file decides any block, so that some block tints its static light
 */
public record PointLightBlocks(String properties, int[] colours, boolean named) {
    /** A block a lighting file decides is this, 100 times its flags and its colour's index, as in common.glsl. */
    static final int LIGHT_BLOCK = 11000;
    static final int LIGHT_ADDON = 1;
    static final int LIGHT_POINT = 2;
    static final int LIGHT_TINTED = 4;
    /** The colours `pointLightColours` holds, `POINT_LIGHT_COLOURS` in common.glsl; index 0 is none. */
    static final int COLOURS = 64;

    private static final List<String> COPPER = Stream.of("", "exposed_", "weathered_", "oxidized_")
        .flatMap(age -> Stream.of(age + "copper_lantern", "waxed_" + age + "copper_lantern")).toList();

    /** The point lights no pack has to name, by Java block id, and their colours. */
    private static final Map<String, Integer> DEFAULTS = Stream.of(
        Stream.of("torch", "wall_torch").map(name -> Map.entry(name, 0xEFE39D)),
        Stream.of("redstone_torch", "redstone_wall_torch").map(name -> Map.entry(name, 0xFF0000)),
        Stream.of("end_rod").map(name -> Map.entry(name, 0xFFFFFF)),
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
        Map<String, Integer> flagsOf = new HashMap<>();
        BuiltInRegistries.BLOCK.forEach(block -> {
            String java = BuiltInRegistries.BLOCK.getKey(block).toString();
            LocalLighting.Light stated = named.get(AddonBlocks.identifierOf(block.defaultBlockState()));
            if (stated != null) {
                colourOf.put(java, stated.colour());
                flagsOf.put(java, LIGHT_TINTED | (stated.point() ? LIGHT_POINT : 0));
            } else if (DEFAULTS.containsKey(java)) {
                colourOf.put(java, DEFAULTS.get(java));
                flagsOf.put(java, LIGHT_POINT);
            }
        });
        List<Integer> distinct = colourOf.values().stream().distinct().sorted().toList();
        if (distinct.size() >= COLOURS) {
            McAddon.LOGGER.warn("The add-ons name {} block light colours, and the {} draws the first {}.",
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
            int id = index == null ? VibrantPackFiles.ADDON_BLOCK
                : LIGHT_BLOCK + 100 * (flagsOf.get(java) | (addon ? LIGHT_ADDON : 0)) + index;
            byId.computeIfAbsent(id, ignored -> new ArrayList<>()).add(java);
        });
        String properties = byId.entrySet().stream()
            .map(entry -> "block." + entry.getKey() + " = " + entry.getValue().stream().sorted()
                .collect(Collectors.joining(" ")) + "\n")
            .collect(Collectors.joining());
        return new PointLightBlocks(properties, colours, flagsOf.values().stream()
            .anyMatch(flags -> (flags & LIGHT_TINTED) != 0));
    }
}
