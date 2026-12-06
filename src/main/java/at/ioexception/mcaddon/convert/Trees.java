package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.List;

/**
 * A Bedrock `minecraft:tree_feature` as Java's `minecraft:tree`, wrapped in this mod's own tree
 * feature, which asks for the ground `may_grow_on` names before the tree grows.
 *
 * Both editions grow their trees from the same shapes, so each Bedrock trunk and canopy becomes the
 * Java trunk placer and foliage placer that build that shape, with the pack's numbers in Java's
 * fields. A field Java has no place for is named against the pack where it is read, and a shape no
 * Java placer builds leaves the tree unconverted. The canopy keys pick the foliage placer; the trunk
 * key picks the trunk placer, and an acacia trunk picks the one its canopy belongs to.
 */
final class Trees {
    private static final String TYPE = "minecraft:tree_feature";

    private static final List<String> CANOPIES = List.of("canopy", "acacia_canopy", "cherry_canopy",
        "fancy_canopy", "mangrove_canopy", "mega_canopy", "mega_pine_canopy", "pine_canopy",
        "poplar_canopy", "roofed_canopy", "spruce_canopy", "random_spread_canopy");

    private Trees() {
    }

    /** The configuration of this mod's tree feature, or null where no Java tree grows this shape. */
    static JsonObject of(JsonObject body) {
        JsonObject tree = body.has("fallen_trunk") ? fallen(body.getAsJsonObject("fallen_trunk")) : standing(body);
        if (tree == null) return null;

        unread(body, "", "base_cluster", "may_replace", "may_grow_through");
        JsonObject placed = new JsonObject();
        placed.add("feature", tree);
        placed.add("placement", new JsonArray());

        JsonObject config = new JsonObject();
        config.add("tree", placed);
        JsonElement ground = body.get("may_grow_on");
        if (ground != null) config.add("may_grow_on", Worldgen.matches(ground));
        return config;
    }

    private static JsonObject standing(JsonObject body) {
        String canopyKey = CANOPIES.stream().filter(body::has).findFirst().orElse(null);
        JsonObject canopy = canopyKey == null ? null : body.getAsJsonObject(canopyKey);

        Trunk trunk = trunk(body, canopyKey);
        if (trunk == null) return null;
        JsonObject foliage = canopy == null ? bare() : foliage(canopyKey, canopy, trunk);
        if (foliage == null) return null;
        JsonObject leaves = canopy == null ? provider(new com.google.gson.JsonPrimitive("minecraft:air"))
            : leaves(canopyKey, canopy);
        if (leaves == null) return null;

        JsonObject config = new JsonObject();
        config.add("trunk_provider", trunk.provider());
        config.add("trunk_placer", trunk.placer());
        config.add("foliage_provider", leaves);
        config.add("foliage_placer", foliage);
        if (body.has("mangrove_roots")) {
            JsonObject roots = roots(body.getAsJsonObject("mangrove_roots"));
            if (roots == null) return null;
            config.add("root_placer", roots);
        }
        JsonObject size = new JsonObject();
        size.addProperty("type", "minecraft:two_layers_feature_size");
        if (trunk.wide()) {
            size.addProperty("lower_size", 1);
            size.addProperty("upper_size", 2);
        }
        config.add("minimum_size", size);
        config.add("decorators", new JsonArray());
        config.addProperty("ignore_vines", true);
        config.add("below_trunk_provider", base(body.get("base_block")));
        return Platform.feature("minecraft:tree", config);
    }

    /**
     * The trunk placer, its log, whether it stands two logs wide, and how much wider Java draws the
     * canopy on top of it than the canopy's own radius.
     */
    private record Trunk(JsonObject placer, JsonObject provider, boolean wide, int radiusOffset) {
    }

    private static Trunk trunk(JsonObject body, String canopyKey) {
        if (body.has("trunk")) return straight(body.getAsJsonObject("trunk"));
        if (body.has("acacia_trunk")) return acacia(body.getAsJsonObject("acacia_trunk"), canopyKey);
        if (body.has("fancy_trunk")) return fancy(body.getAsJsonObject("fancy_trunk"));
        if (body.has("mega_trunk")) return mega(body.getAsJsonObject("mega_trunk"));
        if (body.has("cherry_trunk")) return cherry(body.getAsJsonObject("cherry_trunk"));
        if (body.has("mangrove_trunk")) return mangrove(body.getAsJsonObject("mangrove_trunk"));
        // Java grows a poplar from 26.3 only, and through placers whose fields differ from Bedrock's.
        AddonEntities.unsupported("feature " + TYPE + (body.has("poplar_trunk") ? " poplar_trunk" : " with no trunk"));
        return null;
    }

    private static Trunk straight(JsonObject trunk) {
        unread(trunk, "trunk", "can_be_submerged", "trunk_decoration");
        Span height = Span.of(trunk.get("trunk_height"));
        Span modifier = trunk.has("height_modifier") ? Span.of(trunk.get("height_modifier")) : new Span(0, 0);
        JsonObject placer = heights("minecraft:straight_trunk_placer", height.min() + modifier.min(),
            height.max() - height.min(), modifier.max() - modifier.min());
        return built(placer, trunk, false, 0);
    }

    /** An acacia trunk leans and forks, a roofed canopy sits on a dark oak's and a random spread on an azalea's. */
    private static Trunk acacia(JsonObject trunk, String canopyKey) {
        unread(trunk, "acacia_trunk", "trunk_decoration", "branches");
        int width = (int) Json.number(trunk, "trunk_width", 1);
        JsonObject heights = trunk.getAsJsonObject("trunk_height");
        JsonObject lean = trunk.has("trunk_lean") ? trunk.getAsJsonObject("trunk_lean") : new JsonObject();

        if ("roofed_canopy".equals(canopyKey)) {
            if (width != 2) {
                AddonEntities.unsupported("feature " + TYPE + " acacia_trunk trunk_width under a roofed_canopy");
            }
            unread(lean, "acacia_trunk trunk_lean", "allow_diagonal_growth", "lean_height", "lean_steps",
                "lean_length");
            return built(intervals("minecraft:dark_oak_trunk_placer", heights, false), trunk, true, 0);
        }
        if (width != 1) AddonEntities.unsupported("feature " + TYPE + " acacia_trunk trunk_width");
        if ("random_spread_canopy".equals(canopyKey)) {
            JsonObject placer = intervals("minecraft:bending_trunk_placer", heights, false);
            if (placer == null) return null;
            placer.addProperty("min_height_for_leaves",
                Math.max(1, (int) Json.number(heights, "min_height_for_canopy", 1)));
            Span bend = lean.has("lean_length") ? Span.of(lean.get("lean_length")) : new Span(1, 1);
            placer.add("bend_length", new Span(Math.max(1, bend.min()), Math.max(1, bend.max())).json());
            unread(lean, "acacia_trunk trunk_lean", "allow_diagonal_growth", "lean_height", "lean_steps");
            return built(placer, trunk, false, 0);
        }
        unread(heights, "acacia_trunk trunk_height", "min_height_for_canopy");
        unread(lean, "acacia_trunk trunk_lean", "allow_diagonal_growth", "lean_height", "lean_steps", "lean_length");
        return built(intervals("minecraft:forking_trunk_placer", heights, false), trunk, false, 1);
    }

    /**
     * Java's fancy trunk is Bedrock's with every proportion fixed at the values both editions' own
     * fancy oak states, and its height counts two less than the trees it grows.
     */
    private static Trunk fancy(JsonObject trunk) {
        JsonObject heights = trunk.getAsJsonObject("trunk_height");
        differs(heights, "fancy_trunk trunk_height", "scale", 0.618);
        differs(trunk, "fancy_trunk", "trunk_width", 1);
        differs(trunk, "fancy_trunk", "width_scale", 1);
        differs(trunk, "fancy_trunk", "foliage_altitude_factor", 0.3);
        if (trunk.has("branches")) {
            JsonObject branches = trunk.getAsJsonObject("branches");
            differs(branches, "fancy_trunk branches", "slope", 0.381);
            differs(branches, "fancy_trunk branches", "density", 1);
            differs(branches, "fancy_trunk branches", "min_altitude_factor", 0.2);
        }
        int base = (int) Json.number(heights, "base", 5) - 2;
        int variance = (int) Json.number(heights, "variance", 1);
        return built(heights("minecraft:fancy_trunk_placer", Math.max(0, base), Math.max(0, variance - 1), 0),
            trunk, false, 0);
    }

    /**
     * A mega trunk is Java's giant trunk, and the mega jungle trunk where it carries branches, whose
     * length, slope, spacing and height Java fixes at the values both editions' own jungle tree states.
     */
    private static Trunk mega(JsonObject trunk) {
        unread(trunk, "mega_trunk", "trunk_decoration");
        differs(trunk, "mega_trunk", "trunk_width", 2);
        JsonObject heights = trunk.getAsJsonObject("trunk_height");
        if (!trunk.has("branches")) {
            return built(intervals("minecraft:giant_trunk_placer", heights, false), trunk, true, 0);
        }

        JsonObject branches = trunk.getAsJsonObject("branches");
        unread(branches, "mega_trunk branches", "branch_canopy");
        differs(branches, "mega_trunk branches", "branch_length", 5);
        differs(branches, "mega_trunk branches", "branch_slope", 0.5);
        if (branches.has("branch_interval") && !Span.of(branches.get("branch_interval")).equals(new Span(2, 5))) {
            AddonEntities.unsupported("feature " + TYPE + " mega_trunk branches branch_interval");
        }
        if (branches.has("branch_altitude_factor")) {
            JsonObject altitude = branches.getAsJsonObject("branch_altitude_factor");
            differs(altitude, "mega_trunk branches branch_altitude_factor", "min", 0.5);
            differs(altitude, "mega_trunk branches branch_altitude_factor", "max", 1);
        }
        return built(intervals("minecraft:mega_jungle_trunk_placer", heights, false), trunk, true, 0);
    }

    /** A cherry trunk counts its height intervals and branch ranges with their upper end included. */
    private static Trunk cherry(JsonObject trunk) {
        JsonObject placer = intervals("minecraft:cherry_trunk_placer", trunk.getAsJsonObject("trunk_height"), true);
        if (placer == null) return null;
        JsonObject branches = trunk.has("branches") ? trunk.getAsJsonObject("branches") : new JsonObject();
        unread(branches, "cherry_trunk branches", "branch_canopy");

        JsonObject weights = branches.has("tree_type_weights") ? branches.getAsJsonObject("tree_type_weights") : null;
        JsonArray distribution = new JsonArray();
        List.of("one_branch", "two_branches", "two_branches_and_trunk").forEach(kind -> {
            int weight = weights == null ? 1 : (int) Json.number(weights, kind, 0);
            if (weight <= 0) return;
            JsonObject entry = new JsonObject();
            entry.addProperty("data", distribution.size() + 1);
            entry.addProperty("weight", weight);
            distribution.add(entry);
        });
        if (distribution.isEmpty()) return null;
        JsonObject count = new JsonObject();
        count.addProperty("type", "minecraft:weighted_list");
        count.add("distribution", distribution);
        placer.add("branch_count", count);

        placer.add("branch_horizontal_length", inclusive(branches, "branch_horizontal_length", 2, 4).json());
        Span start = inclusive(branches, "branch_start_offset_from_top", -4, -3);
        JsonObject uniform = new JsonObject();
        uniform.addProperty("min_inclusive", start.min());
        uniform.addProperty("max_inclusive", start.max());
        placer.add("branch_start_offset_from_top", uniform);
        placer.add("branch_end_offset_from_top", inclusive(branches, "branch_end_offset_from_top", -1, 0).json());
        return built(placer, trunk, false, 0);
    }

    /** A mangrove trunk's height and branch fields are Java's upwards branching trunk's under other names. */
    private static Trunk mangrove(JsonObject trunk) {
        unread(trunk, "mangrove_trunk", "trunk_decoration");
        differs(trunk, "mangrove_trunk", "trunk_width", 1);
        JsonObject heights = trunk.getAsJsonObject("trunk_height");
        JsonObject placer = heights("minecraft:upwards_branching_trunk_placer", (int) Json.number(heights, "base", 1),
            (int) Json.number(heights, "height_rand_a", 0), (int) Json.number(heights, "height_rand_b", 0));
        if (placer == null) return null;

        JsonObject branches = trunk.has("branches") ? trunk.getAsJsonObject("branches") : new JsonObject();
        Span steps = branches.has("branch_steps") ? Span.of(branches.get("branch_steps")) : new Span(1, 1);
        placer.add("extra_branch_steps", new Span(Math.max(1, steps.min()), Math.max(1, steps.max())).json());
        placer.add("extra_branch_length", (branches.has("branch_length") ? Span.of(branches.get("branch_length"))
            : new Span(0, 0)).json());
        placer.addProperty("place_branch_per_log_probability", chance(branches.get("branch_chance"), 0));
        placer.addProperty("can_grow_through", "#minecraft:mangrove_logs_can_grow_through");
        return built(placer, trunk, false, 0);
    }

    private static Trunk built(JsonObject placer, JsonObject trunk, boolean wide, int radiusOffset) {
        if (placer == null) return null;
        JsonObject log = provider(trunk.get("trunk_block"));
        return log == null ? null : new Trunk(placer, log, wide, radiusOffset);
    }

    /**
     * A height stated as a base and up to two intervals, each adding a value from nothing up to the
     * interval, the interval itself left out unless `inclusive`.
     */
    private static JsonObject intervals(String type, JsonObject heights, boolean inclusive) {
        if (heights == null) return null;
        JsonElement listed = heights.get("intervals");
        List<JsonElement> intervals = listed != null && listed.isJsonArray()
            ? listed.getAsJsonArray().asList() : List.of();
        if (intervals.size() > 2) {
            AddonEntities.unsupported("feature " + TYPE + " trunk_height with more than two intervals");
            return null;
        }
        int[] spread = new int[2];
        for (int i = 0; i < intervals.size(); i++) {
            spread[i] = Math.max(0, intervals.get(i).getAsInt() - (inclusive ? 0 : 1));
        }
        return heights(type, (int) Json.number(heights, "base", 1), spread[0], spread[1]);
    }

    /** Java's three height fields, or null and a report where they pass what Java takes. */
    private static JsonObject heights(String type, int base, int randomA, int randomB) {
        if (base < 0 || base > 32 || randomA > 24 || randomB > 24) {
            AddonEntities.unsupported("feature " + TYPE + " trunk taller than Java's 32 plus two spreads of 24");
            return null;
        }
        JsonObject placer = new JsonObject();
        placer.addProperty("type", type);
        placer.addProperty("base_height", base);
        placer.addProperty("height_rand_a", randomA);
        placer.addProperty("height_rand_b", randomB);
        return placer;
    }

    /** A placer that grows no leaves, for a trunk the pack gives no canopy. */
    private static JsonObject bare() {
        JsonObject placer = foliagePlacer("minecraft:random_spread_foliage_placer", 1, 0);
        placer.addProperty("foliage_height", 1);
        placer.addProperty("leaf_placement_attempts", 0);
        return placer;
    }

    private static JsonObject foliage(String key, JsonObject canopy, Trunk trunk) {
        return switch (key) {
            case "canopy" -> blob(canopy);
            case "acacia_canopy" -> {
                if (Json.bool(canopy, "simplify_canopy", false)) {
                    AddonEntities.unsupported("feature " + TYPE + " acacia_canopy simplify_canopy");
                }
                yield foliagePlacer("minecraft:acacia_foliage_placer",
                    (int) Json.number(canopy, "canopy_size", 1) - trunk.radiusOffset(), 0);
            }
            case "cherry_canopy" -> cherryCanopy(canopy);
            case "fancy_canopy" -> {
                // Java's fancy foliage widens its middle layers by one past the radius it is given.
                int height = (int) Json.number(canopy, "height", 4);
                JsonObject placer = foliagePlacer("minecraft:fancy_foliage_placer",
                    (int) Json.number(canopy, "radius", 3) - 1, height);
                if (placer != null) placer.addProperty("height", height);
                yield placer;
            }
            case "mega_canopy" -> {
                if (Json.bool(canopy, "simplify_canopy", false)) {
                    AddonEntities.unsupported("feature " + TYPE + " mega_canopy simplify_canopy");
                }
                // Java's jungle foliage lays one layer more than its height.
                Span height = Span.of(canopy.get("canopy_height"));
                if (height.max() != height.min()) {
                    AddonEntities.unsupported("feature " + TYPE + " mega_canopy canopy_height range");
                }
                JsonObject placer = foliagePlacer("minecraft:jungle_foliage_placer",
                    (int) Json.number(canopy, "base_radius", 2), 0);
                if (placer != null) placer.addProperty("height", Math.clamp(height.min() - 1, 0, 16));
                yield placer;
            }
            case "mega_pine_canopy" -> {
                differs(canopy, "mega_pine_canopy", "radius_step_modifier", 3.5);
                JsonObject placer = foliagePlacer("minecraft:mega_pine_foliage_placer",
                    (int) Json.number(canopy, "base_radius", 0), 0);
                if (placer != null) placer.add("crown_height", Span.of(canopy.get("canopy_height")).json());
                yield placer;
            }
            case "pine_canopy" -> {
                JsonObject placer = foliagePlacer("minecraft:pine_foliage_placer",
                    (int) Json.number(canopy, "base_radius", 1), 0);
                if (placer != null) placer.add("height", Span.of(canopy.get("canopy_height")).json());
                yield placer;
            }
            case "roofed_canopy" -> {
                // Java's dark oak foliage lays its outer layers two wider than its radius, its middle
                // layer three wider, and stands four layers tall.
                int outer = (int) Json.number(canopy, "outer_radius", 2);
                differs(canopy, "roofed_canopy", "inner_radius", outer + 1);
                differs(canopy, "roofed_canopy", "canopy_height", 4);
                yield foliagePlacer("minecraft:dark_oak_foliage_placer", outer - 2, 0);
            }
            case "spruce_canopy" -> {
                JsonObject placer = spans("minecraft:spruce_foliage_placer", canopy.get("max_radius"),
                    canopy.get("upper_offset"));
                if (placer != null) placer.add("trunk_height", Span.of(canopy.get("lower_offset")).json());
                yield placer;
            }
            case "random_spread_canopy", "mangrove_canopy" -> {
                unread(canopy, key, "canopy_decoration", "hanging_block", "hanging_block_placement_chance");
                JsonObject placer = spans("minecraft:random_spread_foliage_placer", canopy.get("canopy_radius"), null);
                if (placer == null) yield null;
                Span height = Span.of(canopy.get("canopy_height"));
                placer.add("foliage_height", new Span(Math.max(1, height.min()), Math.max(1, height.max())).json());
                placer.addProperty("leaf_placement_attempts",
                    Math.clamp((int) Json.number(canopy, "leaf_placement_attempts", 1), 0, 256));
                yield placer;
            }
            default -> {
                // Java grows a poplar canopy from 26.3 only, through a placer whose fields differ from Bedrock's.
                AddonEntities.unsupported("feature " + TYPE + " " + key);
                yield null;
            }
        };
    }

    /**
     * A plain canopy as Java's blob foliage, which is the same stack of squares.
     *
     * A Bedrock canopy runs from `canopy_offset.min` to `canopy_offset.max` above the block over the
     * trunk, each layer `min_width` plus the slope's run over its rise times how far it lies below
     * the top, rounded towards nothing. Java's blob runs from its offset down by its height, each
     * layer its radius less one less half its height, rounded the same way, which is the same layer
     * when the slope rises two for every one it runs. Java leaves out a corner of every layer at an
     * even chance and every corner of the layer at the block over the trunk, and a pack asking for
     * another chance, another slope or a canopy reaching below that block is told so.
     */
    private static JsonObject blob(JsonObject canopy) {
        unread(canopy, "canopy", "canopy_decoration");
        JsonObject offset = canopy.has("canopy_offset") ? canopy.getAsJsonObject("canopy_offset") : new JsonObject();
        int top = (int) Json.number(offset, "max", 0);
        int bottom = (int) Json.number(offset, "min", -3);
        JsonObject slope = canopy.has("canopy_slope") ? canopy.getAsJsonObject("canopy_slope") : new JsonObject();
        if ((int) Json.number(slope, "rise", 2) != 2 * (int) Json.number(slope, "run", 1)) {
            AddonEntities.unsupported("feature " + TYPE + " canopy canopy_slope");
        }
        if (top < 0) AddonEntities.unsupported("feature " + TYPE + " canopy canopy_offset below the trunk's top");
        if (!javaVariation(canopy.get("variation_chance"), bottom, top)) {
            AddonEntities.unsupported("feature " + TYPE + " canopy variation_chance");
        }

        int start = Math.max(0, top);
        JsonObject placer = foliagePlacer("minecraft:blob_foliage_placer",
            (int) Json.number(canopy, "min_width", 1) + 1 + start / 2, start);
        if (placer != null) placer.addProperty("height", Math.clamp(start - bottom, 0, 16));
        return placer;
    }

    /** Whether the corner chances are Java's blob's: an even chance, and certain on the layer over the trunk. */
    private static boolean javaVariation(JsonElement declared, int bottom, int top) {
        if (declared == null) return true;
        List<JsonElement> chances = declared.isJsonArray() ? declared.getAsJsonArray().asList() : List.of(declared);
        if (chances.isEmpty()) return true;
        for (int layer = bottom; layer <= top; layer++) {
            double chance = chance(chances.get(Math.min(layer - bottom, chances.size() - 1)), 0);
            if (Math.abs(chance - (layer == 0 ? 1 : 0.5)) > 1e-6) return false;
        }
        return true;
    }

    private static JsonObject cherryCanopy(JsonObject canopy) {
        differs(canopy, "cherry_canopy", "trunk_width", 1);
        Span radius = inclusive(canopy, "radius", 4, 4);
        JsonObject placer = foliagePlacer("minecraft:cherry_foliage_placer", radius.min(), 0);
        if (placer == null) return null;
        placer.add("radius", radius.json());
        Span height = inclusive(canopy, "height", 5, 5);
        placer.add("height", new Span(Math.clamp(height.min(), 4, 16), Math.clamp(height.max(), 4, 16)).json());
        placer.addProperty("wide_bottom_layer_hole_chance", chance(canopy.get("wide_bottom_layer_hole_chance"), 0));
        placer.addProperty("corner_hole_chance", chance(canopy.get("corner_hole_chance"), 0));
        placer.addProperty("hanging_leaves_chance", chance(canopy.get("hanging_leaves_chance"), 0));
        placer.addProperty("hanging_leaves_extension_chance", chance(canopy.get("hanging_leaves_extension_chance"), 0));
        return placer;
    }

    /** A foliage placer whose radius and offset are ranges. */
    private static JsonObject spans(String type, JsonElement radius, JsonElement offset) {
        JsonObject placer = foliagePlacer(type, 0, 0);
        if (placer == null) return null;
        placer.add("radius", Span.of(radius).clamped(16).json());
        placer.add("offset", (offset == null ? new Span(0, 0) : Span.of(offset)).clamped(16).json());
        return placer;
    }

    private static JsonObject foliagePlacer(String type, int radius, int offset) {
        if (radius < 0 || radius > 16 || offset > 16) {
            AddonEntities.unsupported("feature " + TYPE + " canopy wider than Java's 16");
            return null;
        }
        JsonObject placer = new JsonObject();
        placer.addProperty("type", type);
        placer.addProperty("radius", radius);
        placer.addProperty("offset", offset);
        return placer;
    }

    /** The leaves a canopy is made of: `leaf_block`, or `leaf_blocks` paired with their weights. */
    private static JsonObject leaves(String key, JsonObject canopy) {
        JsonElement weighted = canopy.get("leaf_blocks");
        if (weighted == null || !weighted.isJsonArray()) return provider(canopy.get("leaf_block"));

        JsonArray entries = new JsonArray();
        weighted.getAsJsonArray().forEach(pair -> {
            if (!pair.isJsonArray() || pair.getAsJsonArray().size() < 2) return;
            Worldgen.BlockReference block = Worldgen.block(pair.getAsJsonArray().get(0));
            int weight = Math.max(1, (int) Math.round(pair.getAsJsonArray().get(1).getAsDouble()));
            if (block == null) return;
            JsonObject entry = new JsonObject();
            entry.add("data", block.json());
            entry.addProperty("weight", weight);
            entries.add(entry);
        });
        if (entries.isEmpty()) {
            AddonEntities.unsupported("feature " + TYPE + " " + key + " with no leaf block");
            return null;
        }
        JsonObject provider = new JsonObject();
        provider.addProperty("type", Platform.stateProvider("weighted"));
        provider.add("entries", entries);
        return provider;
    }

    /** One block, as a provider placing only it. */
    private static JsonObject provider(JsonElement declared) {
        Worldgen.BlockReference block = Worldgen.block(declared);
        if (block == null) return null;
        JsonObject provider = new JsonObject();
        provider.addProperty("type", Platform.stateProvider("simple"));
        provider.add("state", block.json());
        return provider;
    }

    /**
     * What goes under the trunk: the first `base_block`, unless the ground is already one of them,
     * which keeps grass from staying grass and coarse dirt from turning into dirt. A tree stating no
     * base block leaves its ground alone.
     */
    private static JsonObject base(JsonElement declared) {
        JsonObject provider = new JsonObject();
        provider.addProperty("type", Platform.stateProvider("rule_based"));
        JsonArray rules = new JsonArray();
        provider.add("rules", rules);
        if (declared == null) return provider;

        List<Worldgen.BlockReference> blocks = (declared.isJsonArray() ? declared.getAsJsonArray().asList()
            : List.of(declared)).stream().map(Worldgen::block).filter(java.util.Objects::nonNull).toList();
        if (blocks.isEmpty()) return provider;

        JsonArray ids = new JsonArray();
        blocks.forEach(block -> ids.add(block.id()));
        JsonObject listed = new JsonObject();
        listed.addProperty("type", "minecraft:matching_blocks");
        listed.add("blocks", ids);
        JsonObject unlisted = new JsonObject();
        unlisted.addProperty("type", "minecraft:not");
        unlisted.add("predicate", listed);

        JsonObject rule = new JsonObject();
        rule.add("if_true", unlisted);
        JsonObject then = new JsonObject();
        then.addProperty("type", Platform.stateProvider("simple"));
        then.add("state", blocks.getFirst().json());
        rule.add("then", then);
        rules.add(rule);
        return provider;
    }

    /** Mangrove roots as Java's mangrove root placer, which reads the same fields. */
    private static JsonObject roots(JsonObject roots) {
        unread(roots, "mangrove_roots", "root_decoration");
        JsonObject root = provider(roots.get("root_block"));
        JsonObject muddy = provider(roots.get("muddy_root_block"));
        Worldgen.BlockReference mud = Worldgen.block(roots.get("mud_block"));
        if (root == null || muddy == null || mud == null) return null;

        JsonObject placement = new JsonObject();
        JsonArray through = new JsonArray();
        JsonElement listed = roots.get("roots_may_grow_through");
        if (listed != null && listed.isJsonArray()) {
            listed.getAsJsonArray().forEach(one -> {
                Worldgen.BlockReference block = Worldgen.block(one);
                if (block != null) through.add(block.id());
            });
        }
        placement.add("can_grow_through", through);
        JsonArray mudBlocks = new JsonArray();
        mudBlocks.add(mud.id());
        placement.add("muddy_roots_in", mudBlocks);
        placement.add("muddy_roots_provider", muddy);
        placement.addProperty("max_root_width", Math.clamp((int) Json.number(roots, "max_root_width", 8), 1, 12));
        placement.addProperty("max_root_length", Math.clamp((int) Json.number(roots, "max_root_length", 15), 1, 64));
        // Bedrock states no skew; this is Java's own mangrove's.
        placement.addProperty("random_skew_chance", 0.2);

        JsonObject placer = new JsonObject();
        placer.addProperty("type", "minecraft:mangrove_root_placer");
        placer.add("root_provider", root);
        placer.add("trunk_offset_y", (roots.has("y_offset") ? Span.of(roots.get("y_offset")) : new Span(1, 1)).json());
        placer.add("mangrove_root_placement", placement);
        if (roots.has("above_root")) {
            JsonObject above = roots.getAsJsonObject("above_root");
            JsonObject block = provider(above.get("above_root_block"));
            if (block != null) {
                JsonObject aboveRoot = new JsonObject();
                aboveRoot.add("above_root_provider", block);
                aboveRoot.addProperty("above_root_placement_chance", chance(above.get("above_root_chance"), 0));
                placer.add("above_root_placement", aboveRoot);
            }
        }
        return placer;
    }

    /** A fallen trunk as Java's fallen tree, a stump one log tall with a log lying beside it. */
    private static JsonObject fallen(JsonObject trunk) {
        unread(trunk, "fallen_trunk", "trunk_decoration", "log_decoration_feature", "height_modifier");
        if (trunk.has("stump_height") && !Span.of(trunk.get("stump_height")).equals(new Span(1, 1))) {
            AddonEntities.unsupported("feature " + TYPE + " fallen_trunk stump_height");
        }
        JsonObject log = provider(trunk.get("trunk_block"));
        if (log == null) return null;

        JsonObject config = new JsonObject();
        config.add("trunk_provider", log);
        config.add("log_length", (trunk.has("log_length") ? Span.of(trunk.get("log_length")) : new Span(4, 6))
            .clamped(16).json());
        config.add("stump_decorators", new JsonArray());
        config.add("log_decorators", new JsonArray());
        return Platform.feature("minecraft:fallen_tree", config);
    }

    /**
     * A chance as Bedrock writes one, a numerator over a denominator or a number out of a hundred,
     * as a share of one.
     */
    private static double chance(JsonElement declared, double fallback) {
        if (declared == null) return fallback;
        if (declared.isJsonPrimitive()) return Math.clamp(declared.getAsDouble() / 100, 0, 1);
        if (!declared.isJsonObject()) return fallback;
        JsonObject fraction = declared.getAsJsonObject();
        double denominator = Json.number(fraction, "denominator", 1);
        return denominator <= 0 ? fallback : Math.clamp(Json.number(fraction, "numerator", 0) / denominator, 0, 1);
    }

    /** A range read with its upper end included, as a cherry's are. */
    private static Span inclusive(JsonObject body, String key, int min, int max) {
        JsonElement declared = body.get(key);
        if (declared == null) return new Span(min, max);
        if (declared.isJsonPrimitive()) return new Span(declared.getAsInt(), declared.getAsInt());
        JsonObject range = declared.getAsJsonObject();
        int low = (int) Json.number(range, "range_min", min);
        return new Span(low, Math.max(low, (int) Json.number(range, "range_max", max)));
    }

    /** Names each field the body states that Java's tree has no place for. */
    private static void unread(JsonObject body, String path, String... fields) {
        for (String field : fields) {
            if (body.has(field)) {
                AddonEntities.unsupported("feature " + TYPE + (path.isEmpty() ? " " : " " + path + " ") + field);
            }
        }
    }

    /** Names a field whose stated value differs from the one Java fixes. */
    private static void differs(JsonObject body, String path, String field, double java) {
        if (body.has(field) && Math.abs(Json.number(body, field, java) - java) > 1e-3) {
            AddonEntities.unsupported("feature " + TYPE + " " + path + " " + field);
        }
    }

    /**
     * An inclusive range of whole numbers.
     *
     * Bedrock's tree ranges leave `range_max` out: its own oak states 4 to 7 and grows 4 to 6 logs,
     * as Java's oak does.
     */
    private record Span(int min, int max) {
        static Span of(JsonElement declared) {
            if (declared == null) return new Span(0, 0);
            if (declared.isJsonPrimitive()) return new Span(declared.getAsInt(), declared.getAsInt());
            JsonObject range = declared.getAsJsonObject();
            int low = (int) Json.number(range, "range_min", 0);
            return new Span(low, Math.max(low, (int) Json.number(range, "range_max", low + 1) - 1));
        }

        Span clamped(int limit) {
            return new Span(Math.clamp(min, 0, limit), Math.clamp(max, 0, limit));
        }

        JsonElement json() {
            if (min == max) return new com.google.gson.JsonPrimitive(min);
            JsonObject uniform = new JsonObject();
            uniform.addProperty("type", "minecraft:uniform");
            uniform.addProperty("min_inclusive", min);
            uniform.addProperty("max_inclusive", max);
            return uniform;
        }
    }
}
