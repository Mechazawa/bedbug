package at.ioexception.mcaddon.util;

import at.ioexception.mcaddon.pack.GapReport;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Reads the JSON dialect Bedrock packs are written in.
 *
 * Pack files carry byte order marks, line comments and trailing commas, none of which strict JSON
 * allows, so every read in this mod goes through here rather than through Gson's defaults.
 */
public final class Json {
    private Json() {
    }

    @SuppressWarnings("deprecation")
    public static JsonElement parse(InputStream stream) throws IOException {
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            JsonReader lenient = new JsonReader(reader);
            lenient.setLenient(true);
            return JsonParser.parseReader(lenient);
        }
    }

    /** Pack-authored JSON that arrived as text rather than as a file, read just as leniently. */
    public static JsonElement parse(String source) {
        JsonReader lenient = new JsonReader(new java.io.StringReader(source));
        lenient.setLenient(true);
        return JsonParser.parseReader(lenient);
    }

    public static JsonObject parseObject(Path file) throws IOException {
        try (InputStream stream = Files.newInputStream(file)) {
            JsonElement parsed = parse(stream);
            if (!parsed.isJsonObject()) throw new IOException(file + " is not a JSON object");
            return parsed.getAsJsonObject();
        }
    }

    /** A pack file whose whole body is an array, which is how a flipbook index is written. */
    public static com.google.gson.JsonArray parseArray(Path file) throws IOException {
        try (InputStream stream = Files.newInputStream(file)) {
            JsonElement parsed = parse(stream);
            if (!parsed.isJsonArray()) throw new IOException(file + " is not a JSON array");
            return parsed.getAsJsonArray();
        }
    }

    public static String text(JsonObject json, String key, String fallback) {
        JsonElement value = json == null ? null : json.get(key);
        return value == null || !value.isJsonPrimitive() ? fallback : value.getAsString();
    }

    /** A flag a pack wrote, which Bedrock also takes as a number that is not nothing. */
    public static boolean flag(JsonObject json, String key, boolean fallback) {
        JsonElement value = json == null ? null : json.get(key);
        if (value == null || !value.isJsonPrimitive()) return fallback;
        if (value.getAsJsonPrimitive().isBoolean()) return value.getAsBoolean();
        return number(value, fallback ? 1 : 0) != 0;
    }

    public static boolean bool(JsonObject json, String key, boolean fallback) {
        JsonElement value = json.get(key);
        return value == null || !value.isJsonPrimitive() ? fallback : value.getAsBoolean();
    }

    /**
     * The one way a number a pack wrote is read, which is as leniently as Bedrock reads a pack.
     *
     * A number, a numeric string, and a boolean as one or nothing are numbers. A list is read as its
     * first entry and a `range_min` and `range_max` object as the middle of the two, which is what a
     * field asking for one number gets where a pack wrote the range Bedrock allows there. Anything
     * else is the fallback, and named among the answers of the pack being read, as Bedrock logs a
     * content error and takes the default. A missing field or a JSON null is the fallback alone.
     */
    public static double number(JsonObject json, String key, double fallback) {
        JsonElement value = json == null ? null : json.get(key);
        return value == null ? fallback : number(value, fallback);
    }

    /** {@link #number(JsonObject, String, double)} for a value already in hand. */
    public static double number(JsonElement value, double fallback) {
        if (value == null || value.isJsonNull()) return fallback;
        Double read = number(value);
        if (read != null) return read;

        GapReport.current().malformed(value.toString());
        return fallback;
    }

    /**
     * A number read as leniently as {@link #number(JsonObject, String, double)}, falling back
     * without naming the value against any pack.
     *
     * This is for JSON no pack wrote: what this mod saved or encoded itself, and what a script, a
     * client or the server handed over, where a value that is no number says nothing about a pack.
     */
    public static double numberWithoutReport(JsonObject json, String key, double fallback) {
        JsonElement value = json == null ? null : json.get(key);
        Double read = value == null || value.isJsonNull() ? null : number(value);
        return read == null ? fallback : read;
    }

    private static Double number(JsonElement value) {
        if (value.isJsonArray()) {
            return value.getAsJsonArray().isEmpty() ? null : number(value.getAsJsonArray().get(0));
        }
        if (value.isJsonObject()) {
            JsonObject range = value.getAsJsonObject();
            Double low = range.has("range_min") ? number(range.get("range_min")) : null;
            Double high = range.has("range_max") ? number(range.get("range_max")) : null;
            return low == null || high == null ? null : (low + high) / 2;
        }
        if (!value.isJsonPrimitive()) return null;

        JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (primitive.isNumber()) return primitive.getAsDouble();
        if (primitive.isBoolean()) return primitive.getAsBoolean() ? 1d : 0d;
        try {
            return Double.parseDouble(primitive.getAsString().trim());
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /**
     * A `#rrggbb` colour as the packed integer Java writes one with, or -1 for anything else.
     *
     * Bedrock writes every colour in a pack as that string, and Java's biome effects, its particle
     * tints and its map colours are all one integer.
     */
    public static int colour(String value) {
        if (value == null) return -1;
        try {
            return Integer.parseInt(value.startsWith("#") ? value.substring(1) : value, 16) & 0xFFFFFF;
        } catch (NumberFormatException notAColour) {
            return -1;
        }
    }

    /** Writes the boolean, number and string values an entity property is allowed to hold. */
    public static String encode(Map<String, Object> values) {
        JsonObject json = new JsonObject();
        values.forEach((name, value) -> {
            if (value instanceof Boolean flag) {
                json.addProperty(name, flag);
            } else if (value instanceof Number number) {
                json.addProperty(name, number);
            } else {
                json.addProperty(name, String.valueOf(value));
            }
        });
        return json.toString();
    }

    /** Bedrock writes a single value where a list is allowed, so both shapes reach this. */
    public static List<JsonElement> list(JsonObject json, String key) {
        JsonElement value = json == null ? null : json.get(key);
        if (value == null || value.isJsonNull()) return List.of();
        if (!value.isJsonArray()) return List.of(value);
        return value.getAsJsonArray().asList();
    }
}
