package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Readers for the two shapes Bedrock allows a block component in: the bare value, or an object wrapping it. */
public final class ComponentJson {

    private ComponentJson() {
    }

    /** The bare value the component carries, or the one its object wraps under `key`. */
    public static JsonElement value(JsonObject components, String name, String key) {
        JsonElement component = components.get(name);
        if (component == null || !component.isJsonObject()) return component;
        return key == null ? null : component.getAsJsonObject().get(key);
    }

    public static String text(JsonObject components, String name, String key) {
        JsonElement value = value(components, name, key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
            ? value.getAsString() : null;
    }

    public static boolean flag(JsonObject components, String name, String key) {
        JsonElement value = value(components, name, key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
            && value.getAsBoolean();
    }

    /** A vector is three numbers in an array, or the same three under `x`, `y` and `z`. */
    public static double[] vector(JsonElement value, double x, double y, double z) {
        double[] fallback = {x, y, z};
        if (value == null) return fallback;

        if (value.isJsonArray()) {
            JsonArray numbers = value.getAsJsonArray();
            if (numbers.size() < 3) return fallback;
            return new double[] {
                Json.number(numbers.get(0), 0), Json.number(numbers.get(1), 0), Json.number(numbers.get(2), 0)};
        }
        if (!value.isJsonObject()) return fallback;

        JsonObject axes = value.getAsJsonObject();
        return new double[] {Json.number(axes, "x", x), Json.number(axes, "y", y), Json.number(axes, "z", z)};
    }
}
