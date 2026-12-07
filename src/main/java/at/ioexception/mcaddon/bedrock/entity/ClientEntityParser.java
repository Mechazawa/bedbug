package at.ioexception.mcaddon.bedrock.entity;

import at.ioexception.mcaddon.bedrock.molang.MolangEnvironment;
import at.ioexception.mcaddon.bedrock.molang.MolangExpression;
import at.ioexception.mcaddon.bedrock.molang.MolangParser;
import at.ioexception.mcaddon.convert.SpawnEggAppearance;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.pack.SemVer;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Reads one client entity definition, which is the `description` of a `minecraft:client_entity`. */
public final class ClientEntityParser {

    private ClientEntityParser() {
    }

    public static ClientEntityDefinition read(String name, JsonObject json) {
        JsonObject scripts = json.has("scripts") ? json.getAsJsonObject("scripts") : new JsonObject();

        // A definition naming no engine is as old as a pack goes, so it yields to any that names one.
        SemVer engine = SemVer.tryFrom(json.get("min_engine_version"));

        return new ClientEntityDefinition(
            name,
            engine == null ? SemVer.ZERO : engine,
            json.has("enable_attachables") && json.get("enable_attachables").getAsBoolean(),
            json.has("hide_armor") && json.get("hide_armor").getAsBoolean(),
            expression(scripts, "hide_held_items"),
            json.has("held_item_ignores_lighting")
                && json.get("held_item_ignores_lighting").getAsBoolean(),
            expression(json, "held_item_scale"),
            truthy(scripts, "should_update_effects_offscreen"),
            truthy(scripts, "should_update_bones_and_effects_offscreen"),
            strings(json, "geometry"),
            json.has("queryable_geometry") ? json.get("queryable_geometry").getAsString() : null,
            strings(json, "textures"),
            strings(json, "materials"),
            strings(json, "animations"),
            named(json.getAsJsonArray("animation_controllers")),
            strings(json, "sound_effects"),
            strings(json, "particle_effects"),
            strings(json, "particle_emitters"),
            conditions(json.get("item")),
            gated(scripts.getAsJsonArray("animate")),
            gated(json.getAsJsonArray("render_controllers")),
            statements(scripts, "initialize"),
            statements(scripts, "pre_animation"),
            statements(scripts, "parent_setup"),
            published(scripts.get("variables")),
            scale(scripts, "scale"),
            scale(scripts, "scaleX", "scalex"),
            scale(scripts, "scaleY", "scaley"),
            scale(scripts, "scaleZ", "scalez"),
            SpawnEggAppearance.tryFrom(name, json));
    }

    /**
     * A flag Mojang writes as Molang, such as the `"1.0"` its armadillo and breeze give the
     * offscreen fields, asked once as the definition is read.
     */
    private static boolean truthy(JsonObject json, String field) {
        return json.has(field) && MolangParser.parse(json.get(field)).evaluate(new MolangEnvironment()).truthy();
    }

    /**
     * The first of these Molang fields, null where the pack wrote none.
     *
     * Packs write the per axis scales in either case, which is why each is looked for twice. A
     * number and a boolean are both valid Molang, which is how `held_item_scale` is usually written.
     */
    private static MolangExpression expression(JsonObject json, String... fields) {
        for (String field : fields) {
            JsonElement value = json.get(field);
            if (value != null && !value.isJsonNull()) return MolangParser.parse(value);
        }
        return null;
    }

    /**
     * A scale field, left out and reported where it does not parse.
     *
     * Mojang's wither writes the name of a clip there and Bedrock draws it at its own size, so a
     * scale that does not parse counts as none rather than as 0.
     */
    private static MolangExpression scale(JsonObject json, String... fields) {
        for (String field : fields) {
            JsonElement value = json.get(field);
            if (value == null || value.isJsonNull()) continue;
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return MolangParser.parse(value);

            MolangExpression parsed = MolangParser.tryParse(value.getAsString());
            if (parsed == null) {
                GapReport.current().unsupported("client entity scripts " + field + " that does not parse");
            }
            return parsed;
        }
        return null;
    }

    /**
     * One of the definition's name maps, kept in the order the pack wrote it.
     *
     * The order decides which geometry and texture an entity falls back on when its controllers pick
     * a name it does not carry, so the first entry has to be the pack's first entry.
     */
    private static Map<String, String> strings(JsonObject json, String field) {
        Map<String, String> values = new LinkedHashMap<>();
        if (!json.has(field)) return Map.of();

        for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject(field).entrySet()) {
            if (entry.getValue().isJsonPrimitive()) values.put(entry.getKey(), entry.getValue().getAsString());
        }
        return Collections.unmodifiableMap(values);
    }

    /**
     * A map of names against the Molang test that has to hold for each, kept in the pack's order.
     *
     * An attachable's `item` is written this way: the item's own identifier against a condition,
     * which is what picks one of several attachables offered for the same item.
     */
    private static Map<String, MolangExpression> conditions(JsonElement json) {
        if (json == null || !json.isJsonObject()) return Map.of();

        Map<String, MolangExpression> values = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject().entrySet()) {
            values.put(entry.getKey(), MolangParser.parse(entry.getValue()));
        }
        return Collections.unmodifiableMap(values);
    }

    /**
     * The variables a pack lets whatever this entity carries read back.
     *
     * A pack writes the whole `variable.name` against the one scope Bedrock offers, so every name
     * the block carries is published. The prefix and the case are dropped, because that is how a
     * variable is keyed once an expression has been parsed.
     */
    private static Set<String> published(JsonElement json) {
        if (json == null || !json.isJsonObject()) return Set.of();

        Set<String> names = new LinkedHashSet<>();
        for (String name : json.getAsJsonObject().keySet()) {
            String lower = name.toLowerCase(Locale.ROOT);
            names.add(lower.startsWith("variable.") ? lower.substring("variable.".length())
                : lower.startsWith("v.") ? lower.substring("v.".length()) : lower);
        }
        return Set.copyOf(names);
    }

    /** A list of one-entry objects, which is how a pack writes a map it wants kept in order. */
    private static Map<String, String> named(JsonArray array) {
        Map<String, String> values = new LinkedHashMap<>();
        if (array == null) return Map.of();

        for (JsonElement element : array) {
            if (!element.isJsonObject()) continue;
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                if (entry.getValue().isJsonPrimitive()) values.put(entry.getKey(), entry.getValue().getAsString());
            }
        }
        return Collections.unmodifiableMap(values);
    }

    private static List<ClientEntityDefinition.Gated> gated(JsonArray array) {
        List<ClientEntityDefinition.Gated> entries = new ArrayList<>();
        if (array == null) return List.copyOf(entries);

        for (JsonElement element : array) {
            if (element.isJsonObject()) {
                for (Map.Entry<String, JsonElement> blended : element.getAsJsonObject().entrySet()) {
                    entries.add(new ClientEntityDefinition.Gated(
                        blended.getKey(), MolangParser.parse(blended.getValue())));
                }
            } else {
                entries.add(new ClientEntityDefinition.Gated(element.getAsString(), null));
            }
        }
        return List.copyOf(entries);
    }

    private static List<MolangExpression> statements(JsonObject json, String field) {
        if (!json.has(field)) return List.of();

        JsonElement body = json.get(field);
        // One statement may be written on its own rather than in a list, which `parent_setup` is.
        if (!body.isJsonArray()) return List.of(MolangParser.parse(body));

        List<MolangExpression> parsed = new ArrayList<>();
        for (JsonElement entry : body.getAsJsonArray()) parsed.add(MolangParser.parse(entry));
        return List.copyOf(parsed);
    }

}
