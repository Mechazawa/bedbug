package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.BiomeDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.DataValues;
import at.ioexception.mcaddon.bedrock.behaviour.DimensionDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.FeatureDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.FeatureRuleDefinition;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.structure.McStructure;
import at.ioexception.mcaddon.util.Json;
import at.ioexception.mcaddon.worldgen.BedrockFeatures;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The worldgen half of a behaviour pack, as the data pack registries Java reads it from.
 *
 * Three directories become three registries. A `biomes/` file becomes a `worldgen/biome` entry, a
 * `features/` file becomes a configured feature entry with a bare `worldgen/placed_feature`
 * beside it so another feature can name it, and a `feature_rules/` file becomes a second placed
 * feature carrying the scatter the rule asked for. Which biomes that last one reaches is decided at
 * world load rather than in a file, because a Java biome lists its own features and nothing a data
 * pack writes reaches one from the other side.
 *
 * Where each biome generates is decided in `AddonWorldgen` rather than here, because a Java biome
 * entry says nothing about where the game looks for it.
 */
public final class Worldgen {
    /** Java's eleven decoration steps, which a biome lists one feature list per. */
    private static final int DECORATION_STEPS = 11;

    /**
     * The types that state a position around another feature and become placement modifiers on it,
     * where the other position types are features of this mod's own.
     */
    private static final Set<String> UNWRAPPED = Set.of("minecraft:snap_to_surface_feature",
        "minecraft:surface_relative_threshold_feature", "minecraft:height_difference_filter_feature");

    /** How deep a chain of features stating a position is followed before it is called a loop. */
    private static final int WRAPPER_LIMIT = 8;

    private Worldgen() {
    }

    /**
     * Builds everything the pack's worldgen becomes, and writes it when the conversion is fresh.
     *
     * A cached conversion has the files already. What it still needs is what building them names
     * against the pack, so the entries are built either way.
     */
    public static void write(Path root, boolean fresh, String namespace, List<BiomeDefinition> biomes,
        Map<String, ClientBiomeDefinition> colours, List<FeatureDefinition> features,
        List<FeatureRuleDefinition> rules, List<DimensionDefinition> dimensions) throws IOException {
        // No biome is converted on 1.20.1, so the colours and the fog a resource pack paints one
        // with have nothing to land on either.
        if (!Platform.convertsWorldgen()) {
            colours.keySet().forEach(painted -> GapReport.current()
                .unsupported("resource pack biome colours (needs 1.21 or newer)"));
            dimensions.forEach(dimension -> GapReport.current()
                .unsupported("behaviour pack dimensions (needs 1.21 or newer)"));
            return;
        }

        for (DimensionDefinition dimension : dimensions) {
            if (!Platform.convertsDimensions()) {
                GapReport.current().unsupported("behaviour pack dimensions (needs 26 or newer)");
                continue;
            }

            Names.Identifier id = Names.split(dimension.identifier(), namespace);
            write(fresh, path(root, id, "dimension_type"),
                Platform.dimensionType(dimension.minimumY(), dimension.height()));
            write(fresh, path(root, id, "dimension"),
                voidDimension(id.namespace() + ":" + id.path(), dimension.biome()));
        }

        Map<String, JsonArray> villages = new LinkedHashMap<>();
        for (BiomeDefinition biome : biomes) {
            Names.Identifier id = Names.split(biome.identifier(), namespace);
            write(fresh, path(root, id, "worldgen/biome"),
                biome(biome, colours.getOrDefault(biome.identifier(), ClientBiomeDefinition.NONE)));
            if (biome.villageTag() != null) {
                villages.computeIfAbsent(biome.villageTag(), tag -> new JsonArray())
                    .add(id.namespace() + ":" + id.path());
            }
        }
        for (Map.Entry<String, JsonArray> village : villages.entrySet()) {
            JsonObject tag = new JsonObject();
            tag.addProperty("replace", false);
            tag.add("values", village.getValue());
            write(fresh, path(root, new Names.Identifier("minecraft", village.getKey()), "tags/worldgen/biome"), tag);
        }

        Map<String, FeatureDefinition> byIdentifier = new LinkedHashMap<>();
        features.forEach(feature -> byIdentifier.put(featureId(feature.identifier(), namespace), feature));

        Map<String, JsonObject> leaves = new LinkedHashMap<>();
        Map<String, JsonObject> composites = new LinkedHashMap<>();
        Map<String, JsonObject> carvers = new LinkedHashMap<>();
        byIdentifier.forEach((id, feature) -> {
            if (FeatureDefinition.CARVING.contains(feature.type())) {
                carvers.put(id, typed(BedrockFeatures.CAVE_CARVER, carver(feature, id)));
                return;
            }
            JsonObject leaf = leaf(feature);
            if (leaf != null) {
                leaves.put(id, leaf);
                return;
            }
            JsonObject composite = UNWRAPPED.contains(feature.type()) ? null : composite(feature, namespace);
            if (composite != null) composites.put(id, composite);
        });
        Set<String> placeable = placeable(byIdentifier, leaves.keySet(), composites.keySet(), namespace);

        for (String id : placeable) {
            FeatureDefinition feature = byIdentifier.get(id);
            JsonObject configured = leaves.containsKey(id) ? leaves.get(id) : composites.get(id);
            Names.Identifier at = Names.split(id, namespace);
            if (configured != null) {
                write(fresh, path(root, at, Platform.featureDirectory()), configured);
                JsonObject replaceable = replaceableTag(feature);
                if (replaceable != null) write(fresh, path(root, replaceableTagId(at), "tags/block"), replaceable);
                write(fresh, path(root, at, "worldgen/placed_feature"), placed(id, new JsonArray()));
            } else {
                JsonArray placement = new JsonArray();
                String inner = unwrap(id, byIdentifier, placement, namespace);
                write(fresh, path(root, at, "worldgen/placed_feature"), placed(inner, placement));
            }
        }

        for (Map.Entry<String, JsonObject> carver : carvers.entrySet()) {
            Names.Identifier at = Names.split(carver.getKey(), namespace);
            write(fresh, path(root, at, Platform.featureDirectory()), carver.getValue());
            write(fresh, path(root, at, "worldgen/placed_feature"), placed(carver.getKey(), new JsonArray()));
        }

        for (FeatureRuleDefinition rule : rules) {
            String named = featureId(rule.placesFeature(), namespace);
            if (carvers.containsKey(named) && !rule.placementPass().equals("pregeneration_pass")) {
                // Bedrock runs a carver in the pregeneration pass alone and does nothing with it in
                // any other.
                GapReport.current().unsupported("feature rule placing a carver in " + rule.placementPass());
                continue;
            }
            if (!placeable.contains(named) && !carvers.containsKey(named)) continue;

            // The biome is asked once, at the surface over the chunk's corner, before the scatter
            // moves anywhere: a rule's heights are often below the surface, where Java may answer
            // with a cave biome the pack's filter never named.
            JsonArray placement = new JsonArray();
            JsonObject surface = new JsonObject();
            surface.addProperty("type", "minecraft:heightmap");
            surface.addProperty("heightmap", "WORLD_SURFACE_WG");
            placement.add(surface);
            placement.add(marker("minecraft:biome"));
            JsonObject scatter = new JsonObject();
            scatter.addProperty("type", BedrockFeatures.SCATTER);
            scatter.add("distribution", rule.scatter().body());
            placement.add(scatter);
            String inner = unwrap(named, byIdentifier, placement, namespace);

            write(fresh, path(root, Names.split(rule.identifier(), namespace), "worldgen/placed_feature"),
                placed(inner, placement));
        }
    }

    /**
     * The features that end in something Java can place, each of which gets a placed feature under its
     * own name for others to refer to.
     *
     * A feature naming others is placeable once everything it names is, so a feature naming one that
     * no type here builds, one no pack declares, or itself through a loop is left out. An entry whose
     * reference the game cannot resolve stops the whole data pack loading.
     */
    private static Set<String> placeable(Map<String, FeatureDefinition> features, Set<String> leaves,
        Set<String> composites, String namespace) {
        Set<String> placeable = new LinkedHashSet<>(leaves);
        boolean grew = true;
        while (grew) {
            grew = false;
            for (Map.Entry<String, FeatureDefinition> feature : features.entrySet()) {
                if (placeable.contains(feature.getKey())) continue;
                if (!composites.contains(feature.getKey()) && !UNWRAPPED.contains(feature.getValue().type())) continue;

                List<String> named = references(feature.getValue(), namespace);
                if (named.isEmpty() || !placeable.containsAll(named)) continue;
                placeable.add(feature.getKey());
                grew = true;
            }
        }
        return placeable;
    }

    private static List<String> references(FeatureDefinition feature, String namespace) {
        JsonElement listed = feature.body().get("features");
        switch (feature.type()) {
            case "minecraft:weighted_random_feature", "minecraft:aggregate_feature",
                "minecraft:sequence_feature" -> {
                return listed == null || !listed.isJsonArray() ? List.of() : listed.getAsJsonArray().asList()
                    .stream().map(entry -> featureOf(entry, namespace)).toList();
            }
            case "minecraft:conditional_list" -> {
                JsonElement entries = feature.body().get("conditional_features");
                return entries == null || !entries.isJsonArray() ? List.of() : entries.getAsJsonArray().asList()
                    .stream().filter(JsonElement::isJsonObject)
                    .map(entry -> Json.text(entry.getAsJsonObject(), "places_feature", null))
                    .map(named -> named == null ? null : featureId(named, namespace)).toList();
            }
            case "minecraft:vegetation_patch_feature" -> {
                String vegetation = Json.text(feature.body(), "vegetation_feature", null);
                return vegetation == null ? List.of() : List.of(featureId(vegetation, namespace));
            }
            default -> {
                String wrapped = feature.wraps();
                return wrapped == null ? List.of() : List.of(featureId(wrapped, namespace));
            }
        }
    }

    /**
     * Follows features that state a position Java states as placement modifiers, adding each one's
     * modifiers, to the feature they wrap.
     */
    private static String unwrap(String id, Map<String, FeatureDefinition> features, JsonArray placement,
        String namespace) {
        String named = id;
        for (int step = 0; step < WRAPPER_LIMIT; step++) {
            FeatureDefinition feature = features.get(named);
            if (feature == null || !UNWRAPPED.contains(feature.type())) break;
            wrapperPlacement(feature, placement);
            named = featureId(feature.wraps(), namespace);
        }
        return named;
    }

    private static String featureId(String identifier, String namespace) {
        Names.Identifier id = Names.split(identifier, namespace);
        return id.namespace() + ":" + id.path();
    }

    /**
     * One biome, with everything Java requires and a Bedrock biome never states left empty.
     *
     * The carvers, the features and the spawners are the three of those. A pack fills the second by
     * writing feature rules, the third by writing spawn rules, and Java's own carvers belong to a
     * dimension rather than to anything a pack can add to.
     */
    private static JsonObject biome(BiomeDefinition biome, ClientBiomeDefinition colours) {
        JsonObject json = new JsonObject();
        json.addProperty("has_precipitation", biome.hasPrecipitation());
        json.addProperty("temperature", biome.temperature());
        if (biome.partiallyFrozen()) json.addProperty("temperature_modifier", "frozen");
        json.addProperty("downfall", biome.downfall());

        Platform.biomeEffects(json, colours.tinted(biome.grassColour(), biome.foliageColour()));
        if (biome.grassNoise()) json.getAsJsonObject("effects").addProperty("grass_color_modifier", "swamp");
        if (biome.humid() != null) Platform.fireBurnout(json, biome.humid());

        Platform.emptyCarvers(json);
        JsonArray steps = new JsonArray();
        for (int step = 0; step < DECORATION_STEPS; step++) steps.add(new JsonArray());
        json.add("features", steps);
        Platform.biomeSpawning(json, biome.creatureSpawnProbability());
        return json;
    }

    /**
     * The sky colour Java paints a biome of this temperature with.
     *
     * A Bedrock behaviour pack states no sky colour at all and only some of its resource packs do,
     * so a converted biome without one takes the colour the game computes for every biome it ships
     * rather than a flat blue that would stand out beside them.
     */
    public static int skyColour(float temperature) {
        float scaled = Math.clamp(temperature / 3f, -1f, 1f);
        return hsvToRgb(0.62222224f - scaled * 0.05f, 0.5f + scaled * 0.1f);
    }

    private static int hsvToRgb(float hue, float saturation) {
        int sextant = (int) (hue * 6f) % 6;
        float fraction = hue * 6f - (int) (hue * 6f);
        float low = 1f - saturation;
        float falling = 1f - fraction * saturation;
        float rising = 1f - (1f - fraction) * saturation;

        float red = switch (sextant) {
            case 0, 5 -> 1f;
            case 1 -> falling;
            case 2, 3 -> low;
            default -> rising;
        };
        float green = switch (sextant) {
            case 0 -> rising;
            case 1, 2 -> 1f;
            case 3 -> falling;
            default -> low;
        };
        float blue = switch (sextant) {
            case 0, 1 -> low;
            case 2 -> rising;
            case 3, 4 -> 1f;
            default -> falling;
        };
        return (int) (red * 255f) << 16 | (int) (green * 255f) << 8 | (int) (blue * 255f);
    }

    /**
     * A feature that builds blocks itself, as the configured feature it becomes, or nothing where no
     * type here builds it.
     *
     * An ore vein has a Java feature that takes the same fields and builds the same thing. A single
     * block has Java's `simple_block`, which always asks whether the block can stay where it lands and
     * has nothing for the neighbours a pack may ask for, so it takes a type of this mod's own, and so
     * does a structure template, which Java places only from inside its own features. A tree is
     * Java's tree, built from the trunk and canopy placers that grow the same shape, inside a type
     * of this mod's own that asks for the ground the pack names. Where neither edition's fields
     * line up, a converted entry would be a guess at what the pack meant rather than what it wrote,
     * so the feature is named against the pack instead.
     */
    private static JsonObject leaf(FeatureDefinition feature) {
        JsonObject body = feature.body();
        return switch (feature.type()) {
            case "minecraft:ore_feature" -> typed("minecraft:ore", ore(body));
            case "minecraft:single_block_feature" -> typed(BedrockFeatures.SINGLE_BLOCK, singleBlock(body));
            case "minecraft:geode_feature" -> typed("minecraft:geode", geode(body));
            case "minecraft:sculk_patch_feature" -> typed("minecraft:sculk_patch", sculkPatch(body));
            case "minecraft:fossil_feature" -> typed(BedrockFeatures.FOSSIL, fossil(body));
            case "minecraft:growing_plant_feature" -> typed(BedrockFeatures.GROWING_PLANT, growingPlant(body));
            case "minecraft:multiface_feature" -> typed(BedrockFeatures.MULTIFACE, multiface(body));
            case "minecraft:multipart_block_column_feature" ->
                typed(BedrockFeatures.MULTIPART_BLOCK_COLUMN, multipartColumn(body));
            case "minecraft:partially_exposed_blob_feature" ->
                typed(BedrockFeatures.PARTIALLY_EXPOSED_BLOB, blob(body));
            case "minecraft:tree_feature" -> typed(BedrockFeatures.TREE, Trees.of(body));
            case "minecraft:structure_template_feature" ->
                typed(BedrockFeatures.STRUCTURE_TEMPLATE, structureTemplate(body));
            default -> null;
        };
    }

    /**
     * A feature that places other features, as the configured feature it becomes, or nothing for one
     * Java states as placement modifiers instead.
     */
    private static JsonObject composite(FeatureDefinition feature, String namespace) {
        return switch (feature.type()) {
            case "minecraft:weighted_random_feature" ->
                typed("minecraft:random_selector", weighted(feature.body(), namespace));
            case "minecraft:aggregate_feature" -> typed(BedrockFeatures.AGGREGATE, aggregate(feature, namespace));
            case "minecraft:sequence_feature" -> {
                JsonObject config = aggregate(feature, namespace);
                config.addProperty("early_out", "first_failure");
                config.addProperty("sequence", true);
                yield typed(BedrockFeatures.AGGREGATE, config);
            }
            case "minecraft:conditional_list" ->
                typed(BedrockFeatures.CONDITIONAL_LIST, conditionalList(feature, namespace));
            case "minecraft:search_feature" -> typed(BedrockFeatures.SEARCH, search(feature, namespace));
            case "minecraft:scan_surface" -> {
                JsonObject config = new JsonObject();
                config.addProperty("places_feature", featureId(feature.wraps(), namespace));
                yield typed(BedrockFeatures.SCAN_SURFACE, config);
            }
            case "minecraft:vegetation_patch_feature" -> typed(Json.bool(feature.body(), "waterlogged", false)
                ? "minecraft:waterlogged_vegetation_patch" : "minecraft:vegetation_patch",
                vegetationPatch(feature, namespace));
            case "minecraft:scatter_feature" -> {
                JsonObject config = new JsonObject();
                config.add("distribution", feature.scatter().body());
                config.addProperty("places_feature", featureId(feature.wraps(), namespace));
                yield typed(BedrockFeatures.SCATTER, config);
            }
            default -> null;
        };
    }

    /**
     * One of the three cave carvers, as a feature of this mod's own that carves the chunk it is placed
     * in. The salt is the feature's own name, so two carvers a biome carries cut different caves.
     */
    private static JsonObject carver(FeatureDefinition feature, String id) {
        JsonObject body = feature.body();
        String kind = switch (feature.type()) {
            case "minecraft:nether_cave_carver_feature" -> "nether";
            case "minecraft:underwater_cave_carver_feature" -> "underwater";
            default -> "cave";
        };
        BlockReference fill = block(body.has("fill_with") ? body.get("fill_with")
            : new com.google.gson.JsonPrimitive(kind.equals("underwater") ? "minecraft:water" : "minecraft:air"));
        if (fill == null) return null;

        JsonObject config = new JsonObject();
        config.addProperty("kind", kind);
        config.add("fill", fill.json());
        BlockReference replaceAir = block(body.get("replace_air_with"));
        if (replaceAir != null) config.add("replace_air", replaceAir.json());
        JsonElement width = body.get("width_modifier");
        if (width != null && width.isJsonPrimitive()) config.addProperty("width", width.getAsString());
        if (body.has("skip_carve_chance")) {
            config.addProperty("skip_carve_chance", Math.max(1, (int) Json.number(body, "skip_carve_chance", 1)));
        }
        if (body.has("height_limit")) config.addProperty("height_limit", (int) Json.number(body, "height_limit", 0));
        for (String field : new String[] {"y_scale", "horizontal_radius_multiplier", "vertical_radius_multiplier",
            "floor_level"}) {
            JsonObject range = floatRange(body.get(field));
            if (range != null) config.add(field, range);
        }
        config.addProperty("salt", id.hashCode());
        return config;
    }

    /** A Bedrock `float_range`: one number, a `[min, max]` pair or a `range_min` and `range_max` object. */
    private static JsonObject floatRange(JsonElement declared) {
        if (declared == null) return null;
        float min;
        float max;
        if (declared.isJsonPrimitive()) {
            min = (float) Json.number(declared, 0);
            max = min;
        } else if (declared.isJsonArray() && declared.getAsJsonArray().size() == 2) {
            min = (float) Json.number(declared.getAsJsonArray().get(0), 0);
            max = (float) Json.number(declared.getAsJsonArray().get(1), 0);
        } else if (declared.isJsonObject()) {
            min = (float) Json.number(declared.getAsJsonObject(), "range_min", 0);
            max = (float) Json.number(declared.getAsJsonObject(), "range_max", min);
        } else {
            return null;
        }
        JsonObject range = new JsonObject();
        range.addProperty("min", Math.min(min, max));
        range.addProperty("max", Math.max(min, max));
        return range;
    }

    private static JsonObject aggregate(FeatureDefinition feature, String namespace) {
        JsonArray named = new JsonArray();
        references(feature, namespace).forEach(named::add);

        JsonObject config = new JsonObject();
        config.add("features", named);
        config.addProperty("early_out", Json.text(feature.body(), "early_out", "none"));
        return config;
    }

    /**
     * A geode, which Java builds from the same fields under the same names. Java has no radius and
     * bounds the geode's distance field by an offset either way, which `max_radius` becomes.
     */
    private static JsonObject geode(JsonObject body) {
        JsonObject blocks = new JsonObject();
        for (String[] layer : new String[][] {{"filler", "filling_provider"}, {"inner_layer", "inner_layer_provider"},
            {"alternate_inner_layer", "alternate_inner_layer_provider"}, {"middle_layer", "middle_layer_provider"},
            {"outer_layer", "outer_layer_provider"}}) {
            BlockReference state = block(body.get(layer[0]));
            if (state == null) return null;
            blocks.add(layer[1], Platform.simpleProvider(state.json()));
        }
        JsonArray placements = new JsonArray();
        JsonElement inner = body.get("inner_placements");
        if (inner != null && inner.isJsonArray()) {
            inner.getAsJsonArray().forEach(one -> {
                BlockReference state = block(one);
                if (state != null) placements.add(state.json());
            });
        }
        // Java requires a placement, and a geode stating none never places one.
        boolean placesNothing = placements.isEmpty();
        if (placesNothing) placements.add(block(body.get("filler")).json());
        blocks.add("inner_placements", placements);
        blocks.addProperty("cannot_replace", "#minecraft:features_cannot_replace");
        blocks.addProperty("invalid_blocks", "#minecraft:geode_invalid_blocks");

        JsonObject crack = new JsonObject();
        crack.addProperty("generate_crack_chance", Json.number(body, "generate_crack_chance", 1));
        crack.addProperty("base_crack_size", Json.number(body, "base_crack_size", 2));
        crack.addProperty("crack_point_offset", (int) Json.number(body, "crack_point_offset", 2));

        int radius = (int) Json.number(body, "max_radius", 16);
        JsonObject config = new JsonObject();
        config.add("blocks", blocks);
        config.add("layers", new JsonObject());
        config.add("crack", crack);
        config.addProperty("use_potential_placements_chance",
            placesNothing ? 0 : Json.number(body, "use_potential_placements_chance", 0.35));
        config.addProperty("use_alternate_layer0_chance", Json.number(body, "use_alternate_layer0_chance", 0));
        config.addProperty("placements_require_layer0_alternate",
            Json.bool(body, "placements_require_layer0_alternate", true));
        config.add("outer_wall_distance", between(body, "outer_wall_distance", 4, 5));
        config.add("distribution_points", between(body, "distribution_points", 3, 4));
        config.add("point_offset", between(body, "point_offset", 1, 2));
        config.addProperty("min_gen_offset", -radius);
        config.addProperty("max_gen_offset", radius);
        config.addProperty("noise_multiplier", Json.number(body, "noise_multiplier", 0.05));
        config.addProperty("invalid_blocks_threshold", (int) Json.number(body, "invalid_blocks_threshold", 0));
        return config;
    }

    /** A uniform range written as Bedrock's `min_` and `max_` pair of one name. */
    private static JsonObject between(JsonObject body, String name, int low, int high) {
        JsonObject range = new JsonObject();
        range.addProperty("type", "minecraft:uniform");
        int min = (int) Json.number(body, "min_" + name, low);
        range.addProperty("min_inclusive", min);
        range.addProperty("max_inclusive", Math.max(min, (int) Json.number(body, "max_" + name, high)));
        return range;
    }

    /** A whole number Bedrock writes as one number or as a `range_min` and `range_max` pair. */
    private static JsonElement intProvider(JsonElement declared, int fallback) {
        if (declared != null && declared.isJsonObject()) {
            JsonObject range = new JsonObject();
            range.addProperty("type", "minecraft:uniform");
            int min = (int) Json.number(declared.getAsJsonObject(), "range_min", fallback);
            range.addProperty("min_inclusive", min);
            range.addProperty("max_inclusive", Math.max(min,
                (int) Json.number(declared.getAsJsonObject(), "range_max", min)));
            return range;
        }
        return new com.google.gson.JsonPrimitive(declared != null && declared.isJsonPrimitive()
            ? (int) Json.number(declared, 0) : fallback);
    }

    /**
     * A sculk patch, Java's feature of the same name and the same rounds. Bedrock's cursors are
     * Java's charges.
     */
    private static JsonObject sculkPatch(JsonObject body) {
        if (body.has("can_place_sculk_patch_on")) {
            GapReport.current().unsupported("feature minecraft:sculk_patch_feature can_place_sculk_patch_on");
        }
        JsonObject config = new JsonObject();
        config.addProperty("charge_count", (int) Json.number(body, "cursor_count", 1));
        config.addProperty("amount_per_charge", (int) Json.number(body, "charge_amount", 1));
        config.addProperty("spread_attempts", (int) Json.number(body, "spread_attempts", 1));
        config.addProperty("growth_rounds", (int) Json.number(body, "growth_rounds", 0));
        config.addProperty("spread_rounds", (int) Json.number(body, "spread_rounds", 1));
        //? if <26.3 {
        config.addProperty("extra_rare_growths", 0);
        config.addProperty("catalyst_chance", 0f);
        //?}
        return config;
    }

    private static JsonObject fossil(JsonObject body) {
        BlockReference ore = block(body.has("ore_block") ? body.get("ore_block")
            : new com.google.gson.JsonPrimitive("minecraft:coal_ore"));
        if (ore == null) return null;

        JsonObject config = new JsonObject();
        config.add("ore", ore.json());
        config.addProperty("max_empty_corners", Math.clamp((int) Json.number(body, "max_empty_corners", 4), 0, 8));
        return config;
    }

    /** A growing plant: weighted body and head blocks, and weighted heights each one number or a range. */
    private static JsonObject growingPlant(JsonObject body) {
        JsonArray bodies = weightedStates(body.get("body_blocks"));
        JsonArray heads = weightedStates(body.get("head_blocks"));
        JsonArray heights = new JsonArray();
        JsonElement distribution = body.get("height_distribution");
        if (distribution != null && distribution.isJsonArray()) {
            distribution.getAsJsonArray().forEach(entry -> {
                boolean weighted = entry.isJsonArray() && entry.getAsJsonArray().size() == 2;
                JsonObject height = height(weighted ? entry.getAsJsonArray().get(0) : entry);
                if (height == null) return;
                height.addProperty("weight", weighted ? (int) Json.number(entry.getAsJsonArray().get(1), 0) : 1);
                heights.add(height);
            });
        }
        if (bodies.isEmpty() || heads.isEmpty() || heights.isEmpty()) return null;

        JsonObject config = new JsonObject();
        config.add("body", bodies);
        config.add("head", heads);
        config.add("heights", heights);
        config.addProperty("direction",
            Json.text(body, "growth_direction", "up").equalsIgnoreCase("down") ? "down" : "up");
        config.addProperty("allow_water", Json.bool(body, "allow_water", false));
        JsonObject age = height(body.get("age"));
        if (age != null) config.add("age", age);
        return config;
    }

    /** A height or a `range_min` and `range_max` pair, as the minimum and maximum it is drawn between. */
    private static JsonObject height(JsonElement declared) {
        if (declared == null) return null;
        JsonObject height = new JsonObject();
        if (declared.isJsonObject()) {
            int min = (int) Json.number(declared.getAsJsonObject(), "range_min", 0);
            height.addProperty("min", min);
            height.addProperty("max", Math.max(min, (int) Json.number(declared.getAsJsonObject(), "range_max", min)));
        } else if (declared.isJsonPrimitive()) {
            height.addProperty("min", (int) Json.number(declared, 0));
            height.addProperty("max", (int) Json.number(declared, 0));
        } else {
            return null;
        }
        return height;
    }

    /** A list of `[block, weight]` pairs or bare blocks, as weighted states. */
    private static JsonArray weightedStates(JsonElement declared) {
        JsonArray choices = new JsonArray();
        if (declared == null) return choices;
        List<JsonElement> listed = declared.isJsonArray() ? declared.getAsJsonArray().asList() : List.of(declared);
        listed.forEach(entry -> {
            boolean weighted = entry.isJsonArray() && entry.getAsJsonArray().size() == 2;
            BlockReference state = block(weighted ? entry.getAsJsonArray().get(0) : entry);
            if (state == null) return;
            JsonObject choice = new JsonObject();
            choice.add("state", state.json());
            choice.addProperty("weight",
                weighted ? Math.max(1, (int) Json.number(entry.getAsJsonArray().get(1), 0)) : 1);
            choices.add(choice);
        });
        return choices;
    }

    private static JsonObject multiface(JsonObject body) {
        BlockReference places = block(body.get("places_block"));
        if (places == null) return null;

        JsonObject config = new JsonObject();
        config.add("places", places.json());
        config.addProperty("search_range", Math.clamp((int) Json.number(body, "search_range", 1), 1, 64));
        config.addProperty("chance_of_spreading",
            (float) Math.clamp(Json.number(body, "chance_of_spreading", 0), 0, 1));
        config.addProperty("floor", Json.bool(body, "can_place_on_floor", false));
        config.addProperty("ceiling", Json.bool(body, "can_place_on_ceiling", false));
        config.addProperty("wall", Json.bool(body, "can_place_on_wall", false));
        JsonElement on = body.get("can_place_on");
        if (on != null) config.add("can_place_on", matches(on));
        return config;
    }

    private static JsonObject multipartColumn(JsonObject body) {
        BlockReference tip = block(body.get("tip_block"));
        if (tip == null) return null;
        BlockReference frustum = body.has("frustum_block") ? block(body.get("frustum_block")) : tip;
        BlockReference middle = body.has("middle_block") ? block(body.get("middle_block")) : frustum;
        BlockReference base = body.has("base_block") ? block(body.get("base_block")) : middle;
        if (frustum == null || middle == null || base == null) return null;

        JsonArray heights = new JsonArray();
        JsonElement weighted = body.get("weighted_heights");
        if (weighted != null && weighted.isJsonArray()) {
            weighted.getAsJsonArray().forEach(entry -> {
                boolean pair = entry.isJsonArray() && entry.getAsJsonArray().size() == 2;
                JsonObject height = height(pair ? entry.getAsJsonArray().get(0) : entry);
                if (height == null) return;
                height.addProperty("weight", pair ? (int) Json.number(entry.getAsJsonArray().get(1), 0) : 1);
                heights.add(height);
            });
        } else {
            JsonObject height = height(body.get("height_range"));
            if (height != null) heights.add(height);
        }
        if (heights.isEmpty()) return null;

        JsonObject config = new JsonObject();
        config.add("tip", tip.json());
        config.add("frustum", frustum.json());
        config.add("middle", middle.json());
        config.add("base", base.json());
        config.add("heights", heights);
        config.addProperty("direction", Json.text(body, "direction", "up").toLowerCase(java.util.Locale.ROOT));
        JsonElement on = body.get("may_place_on");
        if (on != null) config.add("may_place_on", matches(on));
        return config;
    }

    private static JsonObject blob(JsonObject body) {
        BlockReference places = block(body.get("places_block"));
        if (places == null) return null;

        JsonObject config = new JsonObject();
        config.add("places", places.json());
        config.addProperty("radius", Math.clamp((int) Json.number(body, "placement_radius_around_floor", 0), 0, 8));
        config.addProperty("probability",
            (float) Math.clamp(Json.number(body, "placement_probability_per_valid_position", 1), 0, 1));
        config.addProperty("exposed_face", Json.text(body, "exposed_face", "up").toLowerCase(java.util.Locale.ROOT));
        return config;
    }

    /**
     * A vegetation patch, Java's feature of the same name and the same fields. Java takes the blocks
     * a patch may replace as a block tag, so the converted pack writes one per patch.
     */
    private static JsonObject vegetationPatch(FeatureDefinition feature, String namespace) {
        JsonObject body = feature.body();
        BlockReference ground = block(body.get("ground_block"));
        String vegetation = Json.text(body, "vegetation_feature", null);
        if (ground == null || vegetation == null) return null;

        Names.Identifier tag = replaceableTagId(Names.split(feature.identifier(), namespace));
        JsonObject config = new JsonObject();
        config.addProperty("replaceable", "#" + tag.namespace() + ":" + tag.path());
        config.add("ground_state", Platform.simpleProvider(ground.json()));
        JsonObject placed = new JsonObject();
        placed.addProperty("feature", featureId(vegetation, namespace));
        placed.add("placement", new JsonArray());
        config.add("vegetation_feature", placed);
        config.addProperty("surface",
            Json.text(body, "surface", "floor").equalsIgnoreCase("ceiling") ? "ceiling" : "floor");
        config.add("depth", intProvider(body.get("depth"), 1));
        config.addProperty("vertical_range", (int) Json.number(body, "vertical_range", 1));
        config.addProperty("extra_bottom_block_chance", (float) Json.number(body, "extra_deep_block_chance", 0));
        config.addProperty("vegetation_chance", (float) Json.number(body, "vegetation_chance", 0));
        config.add("xz_radius", intProvider(body.get("horizontal_radius"), 1));
        config.addProperty("extra_edge_column_chance", (float) Json.number(body, "extra_edge_column_chance", 0));
        return config;
    }

    private static Names.Identifier replaceableTagId(Names.Identifier feature) {
        return new Names.Identifier(feature.namespace(), "mcaddon_replaceable/" + feature.path());
    }

    /** The block tag a vegetation patch replaces, or null for any other feature. */
    private static JsonObject replaceableTag(FeatureDefinition feature) {
        if (!feature.type().equals("minecraft:vegetation_patch_feature")) return null;

        JsonArray values = new JsonArray();
        JsonElement listed = feature.body().get("replaceable_blocks");
        if (listed != null && listed.isJsonArray()) {
            listed.getAsJsonArray().forEach(one -> {
                BlockReference block = block(one);
                if (block == null) return;
                // A pack's own block is not in the registry yet when the tag is written, and a
                // tag naming a block that never arrives fails as a whole.
                JsonObject entry = new JsonObject();
                entry.addProperty("id", block.id());
                entry.addProperty("required", false);
                values.add(entry);
            });
        }
        JsonObject tag = new JsonObject();
        tag.add("values", values);
        return tag;
    }

    /** Each entry's feature and its Molang condition, and whether the list runs until one places. */
    private static JsonObject conditionalList(FeatureDefinition feature, String namespace) {
        JsonArray entries = new JsonArray();
        JsonElement listed = feature.body().get("conditional_features");
        if (listed == null || !listed.isJsonArray()) return null;
        listed.getAsJsonArray().forEach(one -> {
            if (!one.isJsonObject()) return;
            String named = Json.text(one.getAsJsonObject(), "places_feature", null);
            if (named == null) return;
            JsonObject entry = new JsonObject();
            entry.addProperty("feature", featureId(named, namespace));
            String condition = Json.text(one.getAsJsonObject(), "condition", null);
            if (condition != null) entry.addProperty("condition", condition);
            entries.add(entry);
        });

        JsonObject config = new JsonObject();
        config.add("entries", entries);
        config.addProperty("until_placed",
            Json.text(feature.body(), "early_out_scheme", "condition_success").equals("placement_success"));
        return config;
    }

    /** Bedrock's search axes, each as the Java direction the sweep walks. */
    private static final Map<String, String> SEARCH_AXES = Map.of(
        "+x", "east", "x", "east", "-x", "west", "+y", "up", "y", "up", "-y", "down",
        "+z", "south", "z", "south", "-z", "north");

    private static JsonObject search(FeatureDefinition feature, String namespace) {
        JsonObject body = feature.body();
        JsonElement volume = body.get("search_volume");
        if (volume == null || !volume.isJsonObject()) return null;
        JsonElement min = volume.getAsJsonObject().get("min");
        JsonElement max = volume.getAsJsonObject().get("max");
        if (min == null || !min.isJsonArray() || min.getAsJsonArray().size() != 3
            || max == null || !max.isJsonArray() || max.getAsJsonArray().size() != 3) {
            return null;
        }

        JsonArray low = new JsonArray();
        JsonArray high = new JsonArray();
        for (int axis = 0; axis < 3; axis++) {
            int one = (int) Math.floor(Json.number(min.getAsJsonArray().get(axis), 0));
            int other = (int) Math.floor(Json.number(max.getAsJsonArray().get(axis), 0));
            low.add(Math.min(one, other));
            high.add(Math.max(one, other));
        }
        JsonObject config = new JsonObject();
        config.addProperty("places_feature", featureId(feature.wraps(), namespace));
        config.add("min", low);
        config.add("max", high);
        config.addProperty("axis", SEARCH_AXES.getOrDefault(Json.text(body, "search_axis", "+y"), "up"));
        config.addProperty("required_successes", Math.max(1, (int) Json.number(body, "required_successes", 1)));
        return config;
    }

    private static JsonObject typed(String type, JsonObject config) {
        return config == null ? null : Platform.feature(type, config);
    }

    /**
     * A vein of blocks, which both editions state as a size and a list of what may be replaced.
     *
     * A Bedrock rule names one block it places and the blocks that block may replace; Java names one
     * pair per replacement, so a rule listing three replaceable blocks becomes three targets sharing
     * one state. A rule naming nothing to replace may replace anything.
     */
    private static JsonObject ore(JsonObject body) {
        JsonArray targets = new JsonArray();
        JsonElement rules = body.get("replace_rules");
        if (rules != null && rules.isJsonArray()) {
            rules.getAsJsonArray().forEach(one -> {
                if (one.isJsonObject()) addTargets(targets, one.getAsJsonObject());
            });
        } else {
            addTargets(targets, body);
        }
        if (targets.isEmpty()) return null;

        JsonObject config = new JsonObject();
        config.add("targets", targets);
        config.addProperty("size", (int) Json.number(body, "count", 8));
        config.addProperty("discard_chance_on_air_exposure",
            Json.number(body, "discard_chance_on_air_exposure", 0));
        return config;
    }

    private static void addTargets(JsonArray targets, JsonObject rule) {
        BlockReference placed = block(rule.get("places_block"));
        if (placed == null) return;
        JsonObject state = placed.json();

        JsonElement replaceable = rule.get("may_replace");
        List<JsonElement> named = replaceable != null && replaceable.isJsonArray()
            ? replaceable.getAsJsonArray().asList() : List.of();

        if (named.isEmpty()) {
            targets.add(target(alwaysTrue(), state));
            return;
        }
        named.forEach(one -> {
            BlockReference replaced = block(one);
            if (replaced != null) targets.add(target(blockMatch(replaced.id()), state));
        });
    }

    private static JsonObject target(JsonObject predicate, JsonObject state) {
        JsonObject entry = new JsonObject();
        entry.add("target", predicate);
        entry.add("state", state);
        return entry;
    }

    private static JsonObject alwaysTrue() {
        JsonObject predicate = new JsonObject();
        predicate.addProperty("predicate_type", "minecraft:always_true");
        return predicate;
    }

    private static JsonObject blockMatch(String block) {
        JsonObject predicate = new JsonObject();
        predicate.addProperty("predicate_type", "minecraft:block_match");
        predicate.addProperty("block", block);
        return predicate;
    }

    /**
     * A single block, as the configuration of this mod's own single block feature.
     *
     * Bedrock names the faces a neighbour is asked about as `top`, `bottom`, the four directions,
     * `sides` for all four of those and `all` for all six, and the configuration names each face by
     * its Java direction.
     */
    private static JsonObject singleBlock(JsonObject body) {
        JsonElement places = body.get("places_block");
        if (places == null) return null;

        JsonArray choices = new JsonArray();
        List<JsonElement> listed = places.isJsonArray() ? places.getAsJsonArray().asList() : List.of(places);
        listed.forEach(one -> {
            boolean weighted = places.isJsonArray() && one.isJsonObject() && one.getAsJsonObject().has("block");
            BlockReference state = block(weighted ? one.getAsJsonObject().get("block") : one);
            if (state == null) return;

            JsonObject choice = new JsonObject();
            choice.add("state", state.json());
            choice.addProperty("weight",
                weighted ? Math.max(1, (int) Json.number(one.getAsJsonObject(), "weight", 1)) : 1);
            choices.add(choice);
        });
        if (choices.isEmpty()) return null;

        JsonObject config = new JsonObject();
        config.add("places", choices);
        JsonElement replaceable = body.get("may_replace");
        if (replaceable != null) config.add("may_replace", matches(replaceable));

        JsonElement attach = body.get("may_attach_to");
        if (attach != null && attach.isJsonObject()) {
            JsonObject attachment = new JsonObject();
            attachment.add("faces", faces(attach.getAsJsonObject()));
            attachment.addProperty("min_sides_must_attach",
                (int) Json.number(attach.getAsJsonObject(), "min_sides_must_attach", 1));
            attachment.addProperty("auto_rotate", Json.bool(attach.getAsJsonObject(), "auto_rotate", true));
            config.add("may_attach_to", attachment);
        }
        JsonElement shunned = body.get("may_not_attach_to");
        if (shunned != null && shunned.isJsonObject()) {
            config.add("may_not_attach_to", faces(shunned.getAsJsonObject()));
        }

        config.addProperty("enforce_rules", Json.bool(body, "enforce_survivability_rules", false)
            || Json.bool(body, "enforce_placement_rules", false));
        config.addProperty("randomize_rotation", Json.bool(body, "randomize_rotation", false));
        return config;
    }

    /** Bedrock's facings, each as the clockwise turn Java gives a template for it. */
    private static final Map<String, String> FACINGS = Map.of(
        "south", "none", "west", "clockwise_90", "north", "180", "east", "counterclockwise_90");

    /**
     * A structure template, as the configuration of this mod's own structure feature.
     *
     * The structure is named by the Java id the pack's structures are held under, and a facing of
     * `random`, or none, is left out so the feature picks one each time it places.
     */
    private static JsonObject structureTemplate(JsonObject body) {
        String name = Json.text(body, "structure_name", null);
        if (name == null) return null;
        String structure = McStructure.javaName(name);
        if (net.minecraft.resources.Identifier.tryParse(structure) == null) {
            GapReport.current().unsupported("feature minecraft:structure_template_feature structure_name " + name);
            return null;
        }

        JsonObject config = new JsonObject();
        config.addProperty("structure", structure);
        config.addProperty("adjustment_radius", Math.clamp((int) Json.number(body, "adjustment_radius", 0), 0, 16));
        String facing = FACINGS.get(Json.text(body, "facing_direction", "random"));
        if (facing != null) config.addProperty("facing", facing);
        config.addProperty("rotate_around_center", Json.bool(body, "rotate_around_center", false));
        config.addProperty("ground_level", Math.max(0, (int) Json.number(body, "ground_level", 0)));

        JsonObject declared = body.getAsJsonObject("constraints");
        JsonObject constraints = new JsonObject();
        if (declared != null) {
            constraints.addProperty("grounded", declared.has("grounded"));
            constraints.addProperty("unburied", declared.has("unburied"));
            if (declared.get("leveled") instanceof JsonObject leveled) {
                constraints.addProperty("leveled", Math.clamp((int) Json.number(leveled, "max_steepness", 2), 0, 8));
            }
            if (declared.get("block_intersection") instanceof JsonObject intersection) {
                JsonElement allowed = intersection.has("block_allowlist")
                    ? intersection.get("block_allowlist") : intersection.get("block_whitelist");
                JsonObject written = new JsonObject();
                written.add("allowed", allowed == null ? new JsonArray() : matches(allowed));
                written.addProperty("motion_blocking_only",
                    Json.bool(intersection, "only_check_intersection_for_motion_blocking_blocks", false));
                constraints.add("block_intersection", written);
            }
        }
        config.add("constraints", constraints);
        return config;
    }

    /** Bedrock's face names, each as the Java directions it stands for. */
    private static final Map<String, List<String>> FACES = Map.of(
        "top", List.of("up"), "bottom", List.of("down"),
        "north", List.of("north"), "east", List.of("east"), "south", List.of("south"), "west", List.of("west"),
        "sides", List.of("north", "east", "south", "west"),
        "all", List.of("up", "down", "north", "east", "south", "west"));

    private static JsonObject faces(JsonObject bedrock) {
        JsonObject faces = new JsonObject();
        bedrock.entrySet().forEach(face -> FACES.getOrDefault(face.getKey(), List.of()).forEach(direction -> {
            JsonArray listed = faces.has(direction) ? faces.getAsJsonArray(direction) : new JsonArray();
            listed.addAll(matches(face.getValue()));
            faces.add(direction, listed);
        }));
        return faces;
    }

    /** One block reference or a list of them, as the blocks and named states a neighbour is matched by. */
    static JsonArray matches(JsonElement declared) {
        JsonArray matches = new JsonArray();
        List<JsonElement> listed = declared.isJsonArray() ? declared.getAsJsonArray().asList() : List.of(declared);
        listed.forEach(one -> {
            BlockReference reference = block(one);
            if (reference == null) return;

            JsonObject match = new JsonObject();
            match.addProperty("block", reference.id());
            JsonObject properties = new JsonObject();
            reference.properties().forEach(properties::addProperty);
            match.add("properties", properties);
            matches.add(match);
        });
        return matches;
    }

    /**
     * One of several features picked by weight.
     *
     * Java's random selector walks its list and takes the first entry whose own chance comes up,
     * falling through to a default, so a list of weights becomes a list of chances each measured
     * against what is left after the entries before it. The last weight is the default, which is
     * what makes the whole list add up to one.
     */
    private static JsonObject weighted(JsonObject body, String namespace) {
        JsonElement declared = body.get("features");
        if (declared == null || !declared.isJsonArray()) return null;

        List<JsonElement> entries = declared.getAsJsonArray().asList();
        double remaining = 0;
        for (JsonElement entry : entries) remaining += weightOf(entry);
        if (remaining <= 0) return null;

        JsonArray chosen = new JsonArray();
        String fallback = null;
        for (int index = 0; index < entries.size(); index++) {
            String named = featureOf(entries.get(index), namespace);
            if (named == null) continue;

            if (index == entries.size() - 1) {
                fallback = named;
                break;
            }

            double weight = weightOf(entries.get(index));
            JsonObject one = new JsonObject();
            one.addProperty("feature", named);
            one.addProperty("chance", (float) (weight / remaining));
            chosen.add(one);
            remaining -= weight;
        }
        if (fallback == null) return null;

        JsonObject config = new JsonObject();
        config.add("features", chosen);
        config.addProperty("default", fallback);
        return config;
    }

    private static double weightOf(JsonElement entry) {
        return entry.isJsonArray() && entry.getAsJsonArray().size() == 2
            ? Math.max(0, Json.number(entry.getAsJsonArray().get(1), 1)) : 1;
    }

    private static String featureOf(JsonElement entry, String namespace) {
        JsonElement named = entry.isJsonArray() && !entry.getAsJsonArray().isEmpty()
            ? entry.getAsJsonArray().get(0) : entry;
        return named.isJsonPrimitive() ? featureId(named.getAsString(), namespace) : null;
    }

    /**
     * The modifiers one feature that states a position adds to the placement around it.
     *
     * Two have a Java placement modifier that asks the same question, and the height difference
     * filter has one of this mod's own.
     */
    private static void wrapperPlacement(FeatureDefinition feature, JsonArray placement) {
        switch (feature.type()) {
            case "minecraft:surface_relative_threshold_feature" -> {
                JsonObject filter = new JsonObject();
                filter.addProperty("type", "minecraft:surface_relative_threshold_filter");
                filter.addProperty("heightmap", "OCEAN_FLOOR_WG");
                filter.addProperty("max_inclusive",
                    -(int) Json.number(feature.body(), "minimum_distance_below_surface", 0));
                placement.add(filter);
            }
            case "minecraft:snap_to_surface_feature" -> {
                String surface = Json.text(feature.body(), "surface", "floor");
                // Java drops a feature onto the highest block under it and has no modifier that
                // raises one to the ceiling or picks a wall.
                if (!surface.equals("floor")) {
                    GapReport.current().unsupported(
                        "feature minecraft:snap_to_surface_feature surface " + surface);
                }
                JsonObject heightmap = new JsonObject();
                heightmap.addProperty("type", "minecraft:heightmap");
                heightmap.addProperty("heightmap", "OCEAN_FLOOR_WG");
                placement.add(heightmap);
            }
            case "minecraft:height_difference_filter_feature" -> {
                JsonObject filter = new JsonObject();
                filter.addProperty("type", BedrockFeatures.HEIGHT_DIFFERENCE);
                filter.addProperty("search_radius", Math.max(0, (int) Json.number(feature.body(), "search_radius", 0)));
                for (String field : new String[] {"min_required_upward_height_diff",
                    "min_required_downward_height_diff", "max_allowed_upward_height_diff",
                    "max_allowed_downward_height_diff"}) {
                    if (feature.body().has(field)) {
                        filter.addProperty(field, Math.max(0, (int) Json.number(feature.body(), field, 0)));
                    }
                }
                placement.add(filter);
            }
            default -> { }
        }
    }

    private static JsonObject marker(String type) {
        JsonObject modifier = new JsonObject();
        modifier.addProperty("type", type);
        return modifier;
    }

    /**
     * The world a pack's own dimension generates, which is empty space.
     *
     * Bedrock builds every pack dimension empty whatever generator it names, and Java's flat generator
     * with one layer of air is the same world: no terrain, no lakes and no features, so what stands
     * in it is what the pack builds there.
     */
    public static JsonObject voidDimension(String type, String biome) {
        JsonArray layers = new JsonArray();
        JsonObject air = new JsonObject();
        air.addProperty("block", "minecraft:air");
        air.addProperty("height", 1);
        layers.add(air);

        JsonObject settings = new JsonObject();
        settings.add("layers", layers);
        settings.addProperty("biome", biome);
        settings.addProperty("lakes", false);
        settings.addProperty("features", false);
        settings.add("structure_overrides", new JsonArray());

        JsonObject generator = new JsonObject();
        generator.addProperty("type", "minecraft:flat");
        generator.add("settings", settings);

        JsonObject json = new JsonObject();
        json.addProperty("type", type);
        json.add("generator", generator);
        return json;
    }

    private static JsonObject placed(String feature, JsonArray placement) {
        JsonObject json = new JsonObject();
        json.addProperty("feature", feature);
        json.add("placement", placement);
        return json;
    }

    private static Path path(Path root, Names.Identifier id, String directory) {
        return root.resolve("data").resolve(id.namespace()).resolve(directory)
            .resolve(id.path() + ".json");
    }

    private static void write(boolean fresh, Path file, JsonObject content) throws IOException {
        if (!fresh) return;

        Files.createDirectories(file.getParent());
        Files.writeString(file, content.toString(), StandardCharsets.UTF_8);
    }

    /**
     * A Bedrock block reference as the state Java writes one with, or null for a vanilla block Java
     * has nothing for, which is reported.
     *
     * A reference is a name or an object carrying a name and the states beside it, in Bedrock's
     * spelling of both, so `golden_rail` is a powered rail and `log` with `old_log_type` set to
     * `spruce` is a spruce log. A pack's own block is registered after its features are written,
     * so its name is written as it stands and its states, which are its own, are named instead.
     */
    static BlockReference block(JsonElement declared) {
        String name = declared == null ? null : declared.isJsonPrimitive() ? declared.getAsString()
            : declared.isJsonObject() ? Json.text(declared.getAsJsonObject(), "name", null) : null;
        if (name == null) return null;

        JsonObject written = declared.isJsonObject() ? declared.getAsJsonObject().getAsJsonObject("states") : null;
        Map<String, String> states = new LinkedHashMap<>();
        if (written != null) {
            written.entrySet().forEach(state -> states.put(state.getKey(), state.getValue().getAsString()));
        }

        if (DataValues.vanilla(name) == null) {
            if (!states.isEmpty()) GapReport.current().unsupported("feature block states");
            return new BlockReference(BedrockBlockNames.packOwn(name), Map.of());
        }

        BedrockBlockNames.Resolved resolved = BedrockBlockNames.state(name, states,
            detail -> GapReport.current().unsupported("feature " + detail));
        if (resolved == null) {
            GapReport.current().unsupported("feature block " + name);
            return null;
        }

        return new BlockReference(resolved.id(),
            resolved.stated().isEmpty() ? Map.of() : resolved.properties());
    }

    record BlockReference(String id, Map<String, String> properties) {
        JsonObject json() {
            return Platform.blockState(id, properties);
        }
    }
}
