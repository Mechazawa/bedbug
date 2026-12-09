package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The sounds one entity makes, out of the resource pack's `sounds.json`.
 *
 * Bedrock keeps every mob's noises in one file, keyed by entity and then by the moment that plays
 * them. Java asks the mob itself for three of those moments and takes the fourth off the block it is
 * walking on, so those four are answered here and the rest of the moments a Bedrock mob has are
 * named instead.
 *
 * @param events  the sound event named for each moment, under Bedrock's own name for the moment, and
 *                an empty name for a moment written to make no sound
 * @param volume  how loud, or -1 where the entry names no volume
 * @param pitch   the range a pitch is drawn from, or null where the entry names none
 * @param momentVolumes the volume a moment states for itself, which scales the entry's
 * @param momentPitches the pitch range a moment states for itself, which replaces the entry's
 */
public record EntitySounds(Map<String, String> events, double volume, double[] pitch,
    Map<String, Double> momentVolumes, Map<String, double[]> momentPitches) {
    /**
     * The moments Java asks a mob about by itself.
     *
     * The three idle moments beside the plain one are what `minecraft:uses_legacy_ambient_sounds`
     * picks between, so Java's one question about an idle sound reaches each of them. Every other
     * moment is kept as well and is made only where one of the entity's components names it, the way
     * a panic names `panic_sound`, so it is still reported: nothing makes it on its own.
     */
    private static final Set<String> ANSWERED = Set.of("ambient", "ambient.in.air",
        "ambient.in.water", "ambient.baby", "hurt", "death", "step");

    public String event(String moment) {
        return events.get(moment);
    }

    /** How loud a moment is against the entry's own volume, where the moment states one. */
    public double momentVolume(String moment) {
        return momentVolumes.getOrDefault(moment, 1.0);
    }

    /** A pitch from the range a moment states for itself, or null where it states none. */
    public Float momentPitch(String moment, double roll) {
        double[] range = momentPitches.get(moment);
        return range == null ? null : (float) (range[0] + roll * (range[1] - range[0]));
    }

    /** Whether the entry names this moment and makes no sound for it. */
    public boolean silences(String moment) {
        return "".equals(events.get(moment));
    }

    /**
     * A pitch from inside the range the entry names, or null where it names none.
     *
     * @param roll where in the range to land, from zero for the low end to one for the high
     */
    public Float voicePitch(double roll) {
        if (pitch == null) return null;
        return (float) (pitch[0] + roll * (pitch[1] - pitch[0]));
    }

    /**
     * Every entity the file describes, by the name it is keyed under.
     *
     * `defaults` states what a mob naming nothing of its own makes, so each entry is read over the
     * defaults rather than beside them. A pack keys its own mob by that mob's identifier and the
     * vanilla file keys each by its bare name, so the caller matches both spellings.
     */
    public static Map<String, EntitySounds> readAll(BedrockPack pack) {
        return pack.parsed(EntitySounds.class.getName(), () -> {
            Map<String, EntitySounds> found = new LinkedHashMap<>();
            JsonObject body = body(pack);
            reportOtherSections(body);

            try {
                EntitySounds defaults = read(section(section(body, "entity_sounds"), "defaults"), null);
                entities(body).forEach((name, entry) -> found.put(name, read(entry.getAsJsonObject(), defaults)));
            } catch (RuntimeException error) {
                McAddon.LOGGER.warn("Could not read sounds.json: {}", error.toString());
            }
            return Collections.unmodifiableMap(found);
        });
    }

    /**
     * Every entity the file describes less the entries copied unchanged from Mojang's own file,
     * which is what the game's own mobs take: Bedrock gives a mob its own entry where a pack's copy
     * says the same.
     */
    public static Map<String, EntitySounds> readChanged(BedrockPack pack) {
        Map<String, EntitySounds> changed = new LinkedHashMap<>(readAll(pack));
        pack.gaps().during(() -> entities(body(pack)).forEach((name, entry) -> {
            if (MojangCopy.ENTITY_SOUNDS.leftToJava(name, entry)) changed.remove(name);
        }));
        return changed;
    }

    /** The pack's `sounds.json`, or an empty object where it ships none or it cannot be read. */
    private static JsonObject body(BedrockPack pack) {
        Path file = pack.file("sounds.json");
        if (!Files.isRegularFile(file)) return new JsonObject();

        try {
            return Json.parseObject(file);
        } catch (IOException | RuntimeException error) {
            McAddon.LOGGER.warn("Could not read sounds.json: {}", error.toString());
            return new JsonObject();
        }
    }

    /** Each entity entry of the file that is an object, by the name it is keyed under. */
    private static Map<String, JsonElement> entities(JsonObject body) {
        Map<String, JsonElement> entries = new LinkedHashMap<>();
        section(section(body, "entity_sounds"), "entities").entrySet().stream()
            .filter(entry -> entry.getValue().isJsonObject())
            .forEach(entry -> entries.put(entry.getKey(), entry.getValue()));
        return entries;
    }

    /** The entry for one entity, under either spelling of its name. */
    public static EntitySounds of(Map<String, EntitySounds> sounds, String identifier) {
        EntitySounds named = sounds.get(identifier);
        if (named != null) return named;

        int colon = identifier.indexOf(':');
        return colon < 0 ? null : sounds.get(identifier.substring(colon + 1));
    }

    /**
     * What the rest of the file says, which describes a Bedrock client rather than a mob.
     *
     * `block_sounds` is answered through the sound group a block's own `blocks.json` entry names,
     * which is how Java gives a block its sounds, and `individual_event_sounds` is read by
     * `EventSounds`. The other two attach a sound to a moment in the Bedrock interface: a named
     * one-off and the click of a screen.
     */
    private static void reportOtherSections(JsonObject body) {
        for (String section : Set.of("individual_named_sounds", "interactive_sounds")) {
            if (body.has(section)) GapReport.current().unsupported("sounds.json " + section);
        }
    }

    private static JsonObject section(JsonObject body, String name) {
        JsonElement found = body.get(name);
        return found != null && found.isJsonObject() ? found.getAsJsonObject() : new JsonObject();
    }

    static EntitySounds read(JsonObject body, EntitySounds defaults) {
        Map<String, String> events = new LinkedHashMap<>(
            defaults == null ? Map.of() : defaults.events());
        Map<String, Double> volumes = new LinkedHashMap<>(
            defaults == null ? Map.of() : defaults.momentVolumes());
        Map<String, double[]> pitches = new LinkedHashMap<>(
            defaults == null ? Map.of() : defaults.momentPitches());

        for (Map.Entry<String, JsonElement> entry : section(body, "events").entrySet()) {
            if (silent(entry.getValue())) {
                events.put(entry.getKey(), "");
                continue;
            }
            String named = named(entry.getValue());
            if (named == null || named.isBlank()) continue;
            if (!ANSWERED.contains(entry.getKey())) GapReport.current().unsupported("entity sound " + entry.getKey());
            events.put(entry.getKey(), named);
            if (entry.getValue().isJsonObject()) {
                JsonObject moment = entry.getValue().getAsJsonObject();
                if (moment.has("volume")) volumes.put(entry.getKey(), Json.number(moment, "volume", 1));
                double[] range = range(moment.get("pitch"));
                if (range != null) pitches.put(entry.getKey(), range);
            }
        }

        double volume = Json.number(body, "volume",
            defaults == null ? -1 : defaults.volume());
        double[] pitch = range(body.get("pitch"));
        return new EntitySounds(Map.copyOf(events), volume,
            pitch == null && defaults != null ? defaults.pitch() : pitch,
            Map.copyOf(volumes), Map.copyOf(pitches));
    }

    /**
     * Whether a moment is written to make no sound: an empty sound name, or a volume of nothing. A
     * pack silences a mob of the game's own this way, its entry standing in for Mojang's.
     */
    private static boolean silent(JsonElement value) {
        if (value.isJsonPrimitive()) return value.getAsString().isEmpty();
        if (!value.isJsonObject()) return false;

        JsonObject moment = value.getAsJsonObject();
        return "".equals(Json.text(moment, "sound", null)) || Json.number(moment, "volume", 1) == 0;
    }

    /** Bedrock writes a moment as the event name alone or as an object naming it under `sound`. */
    private static String named(JsonElement value) {
        if (value.isJsonPrimitive()) return value.getAsString();
        return value.isJsonObject() ? Json.text(value.getAsJsonObject(), "sound", null) : null;
    }

    /** Null where nothing is written; a single number is a range of no width. */
    static double[] range(JsonElement value) {
        if (value == null) return null;
        if (value.isJsonPrimitive()) {
            return new double[] {Json.number(value, 0), Json.number(value, 0)};
        }
        if (!value.isJsonArray() || value.getAsJsonArray().size() < 2) return null;
        return new double[] {Json.number(value.getAsJsonArray().get(0), 0),
            Json.number(value.getAsJsonArray().get(1), 0)};
    }
}
