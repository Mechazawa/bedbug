package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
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
        "minecraft:partially_frozen", "minecraft:replace_biomes", "minecraft:humidity",
        "minecraft:village_type");

    /** Bedrock's village types by the Java biome tag that lets the same village style generate. */
    private static final Map<String, String> VILLAGES = Map.of(
        "default", "has_structure/village_plains",
        "desert", "has_structure/village_desert",
        "ice", "has_structure/village_snowy",
        "savanna", "has_structure/village_savanna",
        "taiga", "has_structure/village_taiga");

    /**
     * The components Bedrock itself ignores on a pack's own biome: the overworld's and the nether's
     * placement from before `minecraft:replace_biomes`, which place no pack biome today.
     */
    private static final Set<String> IGNORED_BY_BEDROCK =
        Set.of("minecraft:overworld_generation_rules", "minecraft:multinoise_generation_rules");

    /** What a climate states beyond the two numbers Java carries. */
    private static final List<String> CLIMATE_DROPPED = List.of("snow_accumulation");


    public static List<BiomeDefinition> readAll(BedrockPack pack) {
        return pack.parsed(BiomeDefinition.class.getName(), () -> {
            List<BiomeDefinition> biomes = new ArrayList<>();
            for (Path file : pack.list("biomes", ".json")) {
                try {
                    BiomeDefinition biome = read(Json.parseObject(file));
                    if (biome != null) biomes.add(biome);
                } catch (IOException | RuntimeException error) {
                    McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
                }
            }
            return List.copyOf(biomes);
        });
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

        return grassNoise() ? -1 : Json.colour(Json.text(grass.getAsJsonObject(), "tint", null));
    }

    /**
     * Whether the grass is tinted by Bedrock's noise pattern, which only Mojang's swamps state. Java
     * paints its swamp's grass with the same two colour noise, under its `swamp` grass modifier.
     */
    public boolean grassNoise() {
        JsonObject tints = components.get("minecraft:map_tints");
        JsonElement grass = tints == null ? null : tints.get("grass");
        return grass != null && grass.isJsonObject()
            && "noise".equals(Json.text(grass.getAsJsonObject(), "type", "tint"));
    }

    /**
     * Whether `minecraft:humidity` makes the biome humid, which Bedrock says lowers the chance and rate
     * of fire spreading; null where the biome does not say. Java's increased fire burnout makes fire
     * burn out sooner in the biomes its own rule calls humid.
     */
    public Boolean humid() {
        JsonObject humidity = components.get("minecraft:humidity");
        return humidity == null ? null : Json.bool(humidity, "is_humid", false);
    }

    /** The Java biome tag the biome's village type lets villages generate through, or null. */
    public String villageTag() {
        JsonObject village = components.get("minecraft:village_type");
        return village == null ? null : VILLAGES.get(Json.text(village, "type", "default"));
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
            .forEach(name -> GapReport.current().unsupported("biome " + name));
        SurfaceBuilder surface = surface();
        if (surface != null) surface.report();
        Json.list(components.get("minecraft:replace_biomes"), "replacements").stream()
            .filter(entry -> BiomeReplacement.read(entry) == null)
            .forEach(entry -> GapReport.current().unsupported(
                "biome minecraft:replace_biomes entry with no dimension, amount, scale or target Java has"));

        JsonObject village = components.get("minecraft:village_type");
        if (village != null && villageTag() == null) {
            GapReport.current().unsupported("biome minecraft:village_type " + Json.text(village, "type", ""));
        }

        JsonObject climate = components.get("minecraft:climate");
        if (climate != null) {
            GapReport.current().unsupportedFields("biome minecraft:climate", climate, CLIMATE_DROPPED);
        }
    }

    private float number(String component, String field, float fallback) {
        JsonObject body = components.get(component);
        return body == null ? fallback : (float) Json.number(body, field, fallback);
    }
}
