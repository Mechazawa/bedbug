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
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A feature a behaviour pack declares: what gets placed, with no word about where.
 *
 * Bedrock splits worldgen the same way Java does, under other names. A feature says what to build
 * and a feature rule says where, which is Java's configured feature and its placed feature. The
 * split is not in the same place, though: six of Bedrock's feature types state a position rather
 * than a thing. Three of those are stated on the placed feature, so `minecraft:snap_to_surface_feature`
 * around an ore becomes the ore's configured feature with a heightmap written into the placement
 * beside it. A scatter, a search and a surface scan place what they wrap at positions no placed
 * feature reaches, so each is a feature type of this mod's own.
 *
 * Three more are carvers, each a feature of this mod's own that carves the chunk it is placed in.
 * Four have nothing behind them.
 */
public record FeatureDefinition(String identifier, String type, JsonObject body) {

    /** The types that state a thing to build, which is what a Java configured feature holds. */
    public static final Set<String> CONFIGURED = Set.of(
        "minecraft:aggregate_feature", "minecraft:sequence_feature", "minecraft:fossil_feature",
        "minecraft:geode_feature",
        "minecraft:growing_plant_feature", "minecraft:multiface_feature", "minecraft:ore_feature",
        "minecraft:partially_exposed_blob_feature", "minecraft:sculk_patch_feature",
        "minecraft:single_block_feature", "minecraft:structure_template_feature",
        "minecraft:tree_feature", "minecraft:vegetation_patch_feature",
        "minecraft:weighted_random_feature", "minecraft:multipart_block_column_feature");

    /** The types that state where, which Java states on a placed feature. */
    public static final Set<String> PLACEMENT = Set.of(
        "minecraft:scatter_feature", "minecraft:search_feature",
        "minecraft:snap_to_surface_feature", "minecraft:surface_relative_threshold_feature",
        "minecraft:height_difference_filter_feature", "minecraft:scan_surface");

    /** The types that carve, which only a rule in the pregeneration pass places. */
    public static final Set<String> CARVING = Set.of(
        "minecraft:cave_carver_feature", "minecraft:nether_cave_carver_feature",
        "minecraft:underwater_cave_carver_feature");

    /**
     * The types nothing here builds. `minecraft:multi_block_feature` places a block with the
     * `minecraft:multi_block` trait, which no block here has. The other three are named and
     * described by Mojang without the rule that decides where their blocks go.
     */
    public static final Set<String> UNANSWERED = Set.of(
        "minecraft:beards_and_shavers", "minecraft:rect_layout", "minecraft:multi_block_feature",
        "minecraft:horizontal_tree_decoration_feature");

    /** Which field of a placement type names the feature it wraps. */
    private static final Map<String, String> WRAPPED = Map.of(
        "minecraft:scatter_feature", "places_feature",
        "minecraft:search_feature", "places_feature",
        "minecraft:snap_to_surface_feature", "feature_to_snap",
        "minecraft:surface_relative_threshold_feature", "feature_to_place",
        "minecraft:height_difference_filter_feature", "places_feature",
        "minecraft:scan_surface", "scan_surface_feature");

    public static List<FeatureDefinition> readAll(BedrockPack pack) {
        return pack.parsed(FeatureDefinition.class.getName(), () -> {
            List<FeatureDefinition> features = new ArrayList<>();
            for (Path file : pack.list("features", ".json")) {
                try {
                    FeatureDefinition feature = read(Json.parseObject(file));
                    if (feature != null) features.add(feature);
                } catch (IOException | RuntimeException error) {
                    McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
                }
            }
            return List.copyOf(features);
        });
    }

    /**
     * The one feature in a file.
     *
     * Bedrock allows exactly one feature per file and names the type with the only key beside
     * `format_version`, so the type is read off that key rather than out of a field.
     */
    private static FeatureDefinition read(JsonObject root) {
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            if (!entry.getKey().startsWith("minecraft:") || !entry.getValue().isJsonObject()) continue;

            JsonObject body = entry.getValue().getAsJsonObject();
            JsonObject description = body.getAsJsonObject("description");
            String identifier = description == null ? null : Json.text(description, "identifier", null);
            if (identifier != null) return new FeatureDefinition(identifier, entry.getKey(), body);
        }
        return null;
    }

    /** How often and where inside a chunk this feature spreads what it places. */
    public Scatter scatter() {
        JsonElement declared = body.get("distribution");
        return Scatter.of(declared != null && declared.isJsonObject()
            ? declared.getAsJsonObject() : null);
    }

    /** The feature this one wraps, for a type that states a position around another feature. */
    public String wraps() {
        String field = WRAPPED.get(type);
        return field == null ? null : Json.text(body, field, null);
    }

    /**
     * The types this mod builds something out of, which is where the taxonomy stops being a plan.
     *
     * Each is a Java feature that takes the same fields, a feature of this mod's own, or, for the
     * three that filter or move a position, a placement modifier. Everything else is named against
     * the pack.
     */
    public static final Set<String> CONVERTED = Set.of(
        "minecraft:cave_carver_feature", "minecraft:nether_cave_carver_feature",
        "minecraft:underwater_cave_carver_feature", "minecraft:height_difference_filter_feature",
        "minecraft:ore_feature", "minecraft:single_block_feature", "minecraft:tree_feature",
        "minecraft:structure_template_feature", "minecraft:aggregate_feature",
        "minecraft:sequence_feature", "minecraft:weighted_random_feature", "minecraft:scatter_feature",
        "minecraft:snap_to_surface_feature", "minecraft:surface_relative_threshold_feature",
        "minecraft:geode_feature", "minecraft:sculk_patch_feature", "minecraft:fossil_feature",
        "minecraft:vegetation_patch_feature", "minecraft:growing_plant_feature", "minecraft:multiface_feature",
        "minecraft:multipart_block_column_feature", "minecraft:partially_exposed_blob_feature",
        "minecraft:conditional_list", "minecraft:search_feature", "minecraft:scan_surface");

    /** Names the type against the pack when nothing here builds it, and says which kind of gap it is. */
    public void report() {
        if (CONVERTED.contains(type)) return;

        if (CONFIGURED.contains(type) || PLACEMENT.contains(type)) {
            // Java has a feature of roughly this kind and states it out of other fields, so what a
            // converted entry held would be a guess at the pack's intent rather than what it wrote.
            GapReport.current().unsupported("feature " + type + ", which no Java feature takes the fields of");
        } else {
            GapReport.current().unsupported("feature " + type);
        }
    }
}
