package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.molang.MolangEnvironment;
import at.ioexception.mcaddon.bedrock.molang.MolangParser;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * A block a behaviour pack declares.
 *
 * `minecraft:material_instances` names a face or `*` for all of them, and the texture it names is a
 * key in the resource pack's `terrain_texture.json` rather than a path, the same indirection items
 * use.
 *
 * The components are kept as the pack wrote them, because Bedrock allows most of them in two
 * shapes: the bare value, and an object wrapping it. {@link at.ioexception.mcaddon.block.BlockComponents}
 * is what reads them.
 */
public record BlockDefinition(String identifier, Map<String, String> faceTextures, String geometry,
    boolean transparent, JsonObject components, Map<String, List<JsonElement>> states,
    List<Permutation> permutations, JsonObject events, JsonObject traits) {

    /**
     * The states a trait adds, by the name `enabled_states` turns each on with, and the values each
     * takes in the order Mojang lists them.
     *
     * `minecraft:corner_and_cardinal_direction` turns on the cardinal direction and a corner beside
     * it. Working out the corner needs the neighbouring stairs this mod does not look at, so it adds
     * the direction alone and the corner is reported.
     */
    public static final Map<String, Map<String, List<String>>> TRAIT_STATES = Map.of(
        "minecraft:cardinal_direction",
        Map.of("minecraft:cardinal_direction", List.of("north", "south", "east", "west")),
        "minecraft:corner_and_cardinal_direction",
        Map.of("minecraft:cardinal_direction", List.of("north", "south", "east", "west")),
        "minecraft:facing_direction",
        Map.of("minecraft:facing_direction", List.of("down", "up", "north", "south", "east", "west")),
        "minecraft:block_face",
        Map.of("minecraft:block_face", List.of("down", "up", "north", "south", "east", "west")),
        "minecraft:vertical_half",
        Map.of("minecraft:vertical_half", List.of("bottom", "top")));

    /** One `permutations` entry: the components that apply while its Molang condition holds. */
    public record Permutation(String condition, JsonObject components) {
    }

    public static List<BlockDefinition> readAll(BedrockPack pack) {
        return pack.parsed(BlockDefinition.class.getName(), () -> {
            List<BlockDefinition> blocks = new ArrayList<>();
            for (Path file : pack.list("blocks", ".json")) {
                try {
                    BlockDefinition block = read(Json.parseObject(file));
                    if (block != null) blocks.add(block);
                } catch (IOException | RuntimeException error) {
                    McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
                }
            }
            return List.copyOf(blocks);
        });
    }

    private static BlockDefinition read(JsonObject root) {
        JsonObject body = root.has("minecraft:block") && root.get("minecraft:block").isJsonObject()
            ? root.getAsJsonObject("minecraft:block") : null;
        if (body == null) return null;

        JsonObject description = body.getAsJsonObject("description");
        String identifier = description == null ? null : Json.text(description, "identifier", null);
        if (identifier == null) return null;

        JsonObject components = object(body, "components");

        Map<String, String> faces = new LinkedHashMap<>();
        boolean transparent = false;
        for (Map.Entry<String, JsonElement> entry
            : object(components, "minecraft:material_instances").entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            JsonObject instance = entry.getValue().getAsJsonObject();
            String texture = Json.text(instance, "texture", null);
            if (texture != null) faces.put(entry.getKey(), texture);
            transparent |= !"opaque".equals(Json.text(instance, "render_method", "opaque"));
        }

        Map<String, List<JsonElement>> states = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : object(description, "states").entrySet()) {
            List<JsonElement> values = new ArrayList<>();
            if (entry.getValue().isJsonArray()) {
                entry.getValue().getAsJsonArray().forEach(values::add);
            } else if (entry.getValue().isJsonObject()) {
                // A range is written as `{"values": {"min": 0, "max": 3}}`.
                JsonObject range = object(entry.getValue().getAsJsonObject(), "values");
                if (range.has("min") && range.has("max")) {
                    int highest = (int) Json.number(range, "max", 0);
                    for (int value = (int) Json.number(range, "min", 0); value <= highest; value++) {
                        values.add(new com.google.gson.JsonPrimitive(value));
                    }
                }
            }
            if (!values.isEmpty()) states.put(entry.getKey(), values);
        }

        List<Permutation> permutations = new ArrayList<>();
        for (JsonElement element : Json.list(body, "permutations")) {
            if (!element.isJsonObject()) continue;
            JsonObject permutation = element.getAsJsonObject();
            permutations.add(new Permutation(Json.text(permutation, "condition", "1"),
                object(permutation, "components")));
        }

        JsonObject traits = object(description, "traits");
        traitStates(traits).forEach(states::putIfAbsent);

        return new BlockDefinition(identifier, faces, geometry(components), transparent,
            components, states, permutations, object(body, "events"), traits);
    }

    /**
     * The states the placement traits add, after the pack's own.
     *
     * A trait whose states depend on what stands around the block, and the two placement states
     * this mod has no reading of, are reported rather than added.
     */
    private static Map<String, List<JsonElement>> traitStates(JsonObject traits) {
        Map<String, List<JsonElement>> added = new LinkedHashMap<>();
        for (String trait : traits.keySet()) {
            if (!trait.equals("minecraft:placement_direction") && !trait.equals("minecraft:placement_position")) {
                GapReport.current().unsupported("block trait " + trait);
                continue;
            }
            for (JsonElement enabled : Json.list(object(traits, trait), "enabled_states")) {
                String name = enabled.isJsonPrimitive() ? enabled.getAsString() : "";
                Map<String, List<String>> states = TRAIT_STATES.get(name);
                if (states == null) {
                    GapReport.current().unsupported(trait + " " + name);
                    continue;
                }
                if (name.equals("minecraft:corner_and_cardinal_direction")) {
                    GapReport.current().unsupported(trait + " minecraft:corner");
                }
                states.forEach((state, values) -> added.put(state,
                    values.stream().map(value -> (JsonElement) new JsonPrimitive(value)).toList()));
            }
        }
        return added;
    }

    /**
     * The components that apply while the block holds these states: its own, with every permutation
     * whose condition holds laid over them in the order the pack wrote them, so the last one wins.
     */
    public JsonObject componentsFor(Map<String, JsonElement> chosen) {
        JsonObject merged = components.deepCopy();
        if (permutations.isEmpty()) return merged;

        MolangEnvironment environment = BlockStateQueries.of(chosen).environment();

        for (Permutation permutation : permutations) {
            if (!MolangParser.parse(permutation.condition()).evaluate(environment).truthy()) continue;
            permutation.components().entrySet().forEach(entry -> merged.add(entry.getKey(), entry.getValue()));
        }
        return merged;
    }

    /**
     * Whether `minecraft:geometry` draws a bone while the block holds these states.
     *
     * `bone_visibility` maps a bone's name to Molang over the block's states, or to a boolean, and a
     * bone it leaves out is drawn. Bone names are compared without regard to case, as Bedrock does.
     * A bone hidden here hides its own cubes and not its children's, as `part_visibility` does.
     */
    public Predicate<String> drawsBone(Map<String, JsonElement> chosen) {
        JsonElement component = componentsFor(chosen).get("minecraft:geometry");
        JsonObject visibility = component != null && component.isJsonObject()
            ? object(component.getAsJsonObject(), "bone_visibility") : new JsonObject();
        if (visibility.isEmpty()) return bone -> true;

        MolangEnvironment environment = BlockStateQueries.of(chosen).environment();
        Map<String, Boolean> drawn = new HashMap<>();
        visibility.entrySet().forEach(entry -> drawn.put(entry.getKey().toLowerCase(Locale.ROOT),
            MolangParser.parse(entry.getValue()).evaluate(environment).truthy()));
        return bone -> drawn.getOrDefault(bone.toLowerCase(Locale.ROOT), true);
    }

    /** The state the block is placed in when nothing picks another: each state's first value. */
    public Map<String, JsonElement> defaultStates() {
        Map<String, JsonElement> chosen = new LinkedHashMap<>();
        states.forEach((name, values) -> {
            if (!values.isEmpty()) chosen.put(name, values.get(0));
        });
        return chosen;
    }

    /** The named member, or an empty object when the pack left it out or wrote something else. */
    private static JsonObject object(JsonObject json, String name) {
        JsonElement value = json == null ? null : json.get(name);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    /** The geometry is written either as the bare identifier or as an object carrying it. */
    public static String geometry(JsonObject components) {
        JsonElement value = components.get("minecraft:geometry");
        if (value == null) return null;
        if (value.isJsonPrimitive()) return value.getAsString();
        return value.isJsonObject() ? Json.text(value.getAsJsonObject(), "identifier", null) : null;
    }
}
