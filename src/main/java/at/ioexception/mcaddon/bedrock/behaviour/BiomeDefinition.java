package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A biome a behaviour pack declares.
 *
 * The two editions describe a biome from opposite ends. Bedrock states the climate a player feels,
 * the material the surface is built from and a list of tags every other file selects on; Java states
 * a climate the biome source searches in, the colours a client draws with, and the carvers, features
 * and spawners that fill it. What both hold is the climate and the colours. Where the biome
 * generates is its `minecraft:replace_biomes`, which takes a share of vanilla biomes.
 *
 * Surfaces and heights have no field on a Java biome at all: Java states those in
 * `worldgen/noise_settings` and in density functions, one set for a whole dimension rather than one
 * per biome. A surface builder becomes a rule laid ahead of the dimension's (`SurfaceBuilder`); every
 * component naming a height is reported against the pack.
 */
public record BiomeDefinition(String identifier, List<String> tags,
    Map<String, JsonObject> components) {

    /** The components a converted biome carries something of. Anything else is reported. */
    private static final Set<String> READ = Set.of(
        "minecraft:climate", "minecraft:tags",
        "minecraft:map_tints", "minecraft:creature_spawn_probability",
        "minecraft:partially_frozen", "minecraft:replace_biomes");

    /**
     * The components Bedrock itself ignores on a pack's own biome: the overworld's and the nether's
     * placement from before `minecraft:replace_biomes`, which place no pack biome today.
     */
    private static final Set<String> IGNORED_BY_BEDROCK =
        Set.of("minecraft:overworld_generation_rules", "minecraft:multinoise_generation_rules");

    /** What a climate states beyond the two numbers Java carries. */
    private static final List<String> CLIMATE_DROPPED = List.of("snow_accumulation");


    public static List<BiomeDefinition> readAll(BedrockPack pack) {
        List<BiomeDefinition> biomes = new ArrayList<>();
        for (Path file : pack.list("biomes", ".json")) {
            try {
                BiomeDefinition biome = read(Json.parseObject(file));
                if (biome != null) biomes.add(biome);
            } catch (IOException | RuntimeException error) {
                McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
            }
        }
        return biomes;
    }

    private static BiomeDefinition read(JsonObject root) {
        JsonObject body = root.has("minecraft:biome") && root.get("minecraft:biome").isJsonObject()
            ? root.getAsJsonObject("minecraft:biome") : null;
        if (body == null) return null;

        JsonObject description = body.getAsJsonObject("description");
        String identifier = description == null ? null : Json.text(description, "identifier", null);
        if (identifier == null) return null;

        Map<String, JsonObject> components = new LinkedHashMap<>();
        JsonObject declared = body.getAsJsonObject("components");
        if (declared != null) {
            for (Map.Entry<String, JsonElement> entry : declared.entrySet()) {
                components.put(entry.getKey(), entry.getValue().isJsonObject()
                    ? entry.getValue().getAsJsonObject() : new JsonObject());
            }
        }
        return new BiomeDefinition(identifier, tags(components.get("minecraft:tags")), components);
    }

    private static List<String> tags(JsonObject component) {
        List<String> found = new ArrayList<>();
        if (component == null || !component.has("tags")) return found;

        JsonElement declared = component.get("tags");
        if (!declared.isJsonArray()) return found;

        declared.getAsJsonArray().forEach(one -> {
            if (one.isJsonPrimitive()) found.add(one.getAsString());
        });
        return found;
    }


    public float temperature() {
        return number("minecraft:climate", "temperature", 0.8f);
    }

    public float downfall() {
        return number("minecraft:climate", "downfall", 0.4f);
    }

    /** Bedrock states no precipitation flag, and a biome nothing falls in is one with no downfall. */
    public boolean hasPrecipitation() {
        return downfall() > 0f;
    }

    /** Java's `frozen` temperature modifier, which is what Bedrock calls a partially frozen biome. */
    public boolean partiallyFrozen() {
        return components.containsKey("minecraft:partially_frozen");
    }

    /** How likely a chunk of this biome is to have mobs in it when it is first generated. */
    public float creatureSpawnProbability() {
        return number("minecraft:creature_spawn_probability", "probability", 0.1f);
    }

    /** The grass colour the biome paints a map with, as a packed integer, or -1 for none. */
    public int grassColour() {
        JsonObject tints = components.get("minecraft:map_tints");
        if (tints == null) return -1;

        JsonElement grass = tints.get("grass");
        if (grass == null) return -1;
        if (grass.isJsonPrimitive()) return Json.colour(grass.getAsString());

        JsonObject body = grass.getAsJsonObject();
        // A grass tint stated as noise is sampled per block by Bedrock's own renderer. Java offers
        // two named modifiers instead, one per vanilla biome that uses them, and no way to say which
        // a pack meant.
        if ("noise".equals(Json.text(body, "type", "tint"))) {
            AddonEntities.unsupported("biome minecraft:map_tints grass noise");
            return -1;
        }
        return Json.colour(Json.text(body, "tint", null));
    }

    public int foliageColour() {
        JsonObject tints = components.get("minecraft:map_tints");
        return tints == null ? -1 : Json.colour(Json.text(tints, "foliage", null));
    }

    /** The entries of `minecraft:replace_biomes` that name something Java can replace. */
    public List<BiomeReplacement> replacements() {
        return Json.list(components.get("minecraft:replace_biomes"), "replacements").stream()
            .map(BiomeReplacement::read)
            .filter(Objects::nonNull)
            .toList();
    }

    /** The materials the biome's surface is built from, or null when it states none. */
    public SurfaceBuilder surface() {
        return SurfaceBuilder.tryFrom(components);
    }

    /** Names every component the conversion has no Java field for, against the pack that wrote it. */
    public void report() {
        components.keySet().stream().filter(name -> !READ.contains(name) && !IGNORED_BY_BEDROCK.contains(name)
                && !SurfaceBuilder.names(name))
            .forEach(name -> AddonEntities.unsupported("biome " + name));
        SurfaceBuilder surface = surface();
        if (surface != null) surface.report();
        Json.list(components.get("minecraft:replace_biomes"), "replacements").stream()
            .filter(entry -> BiomeReplacement.read(entry) == null)
            .forEach(entry -> AddonEntities.unsupported(
                "biome minecraft:replace_biomes entry with no dimension, amount, scale or target Java has"));

        JsonObject climate = components.get("minecraft:climate");
        if (climate != null) {
            AddonEntities.unsupportedFields("biome minecraft:climate", climate, CLIMATE_DROPPED);
        }
    }

    private float number(String component, String field, float fallback) {
        JsonObject body = components.get(component);
        return body == null ? fallback : (float) Json.number(body, field, fallback);
    }
}
