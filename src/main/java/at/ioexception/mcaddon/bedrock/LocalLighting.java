package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A resource pack's `local_lighting/local_lighting.json`: which blocks are Bedrock's point lights, and
 * in what colour.
 *
 * Read from the Bedrock client 1.26.65.1 (FINDINGS-RE 117.6.4): the file holds, under
 * `minecraft:local_light_settings`, an entry per block identifier with a `light_type` of `point_light`
 * or `static_light` and an optional `light_color`. Only `point_light` makes a light, in the stated
 * colour, white where none is stated. An entry stating any other type, or none, is a static light.
 * Every entry, whatever its type, colours the block's static block light (FINDINGS-RE 125.1). The packs'
 * entries are laid over each other, a later pack's entry for a block replacing an earlier one's.
 *
 * @param blocks each block a pack names, by its Bedrock identifier
 */
public record LocalLighting(Map<String, Light> blocks) {
    public static final LocalLighting NONE = new LocalLighting(Map.of());
    private static final String FILE = "local_lighting/local_lighting.json";
    private static final int WHITE = 0xFFFFFF;

    /**
     * @param point  the block is a point light; a static light is none
     * @param colour its colour as `0xRRGGBB`
     */
    public record Light(boolean point, int colour) {
    }

    /** The blocks the packs name, a later pack's entry for a block replacing an earlier one's. */
    public static LocalLighting of(List<ConvertedPack> packs) {
        Map<String, Light> blocks = new LinkedHashMap<>();
        packs.forEach(converted -> blocks.putAll(of(converted.pack()).blocks()));
        return new LocalLighting(Map.copyOf(blocks));
    }

    /** The pack's own entries, none where it ships no such file or one that does not read. */
    public static LocalLighting of(BedrockPack pack) {
        if (!pack.has(FILE)) return NONE;
        return pack.parsed(LocalLighting.class.getName(), () -> {
            try {
                JsonObject settings = Json.parseObject(pack.file(FILE))
                    .getAsJsonObject("minecraft:local_light_settings");
                if (settings == null) return NONE;
                Map<String, Light> blocks = new LinkedHashMap<>();
                settings.entrySet().stream().filter(entry -> entry.getValue().isJsonObject()).forEach(entry -> {
                    JsonObject light = entry.getValue().getAsJsonObject();
                    blocks.put(entry.getKey(), new Light("point_light".equals(Json.text(light, "light_type", "")),
                        colour(light.get("light_color"))));
                });
                return new LocalLighting(Map.copyOf(blocks));
            } catch (IOException | RuntimeException error) {
                McAddon.LOGGER.warn("Could not read {} of {}: {}", FILE, pack.displayName(), error.toString());
                return NONE;
            }
        });
    }

    /** A colour written as `#rrggbb` or as three bytes, white where none or neither is written. */
    private static int colour(JsonElement value) {
        if (value == null) return WHITE;
        if (value.isJsonArray() && value.getAsJsonArray().size() >= 3) {
            int packed = 0;
            for (int i = 0; i < 3; i++) {
                packed = packed << 8 | Math.clamp((long) Json.number(value.getAsJsonArray().get(i), 255), 0, 255);
            }
            return packed;
        }
        int packed = value.isJsonPrimitive() ? Json.colour(value.getAsString()) : -1;
        return packed < 0 ? WHITE : packed;
    }
}
