package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One value a Bedrock renderer settings file states across the day, in the ticks Java counts.
 *
 * Bedrock writes such a value three ways: a bare number, a colour, or a map from a time of day to
 * either of those. All three arrive here as a list of stops, so a field that turns out to be
 * constant and a field that sweeps the whole day are read by the same code.
 *
 * A stop carries one channel for a number and three for a colour.
 *
 * The two editions start the day in different places. Bedrock's time of day runs from nought to one
 * with noon at nought, which is what puts the vanilla sunset at 0.25 and the sunrise at 0.75. Java
 * counts ticks from sunrise with noon at 6000, so a Bedrock time reaches Java a quarter of a day
 * later.
 */
public record Keyframes(List<Stop> stops) {

    /** One moment, and the value at it. */
    public record Stop(int ticks, List<Float> channels) {
    }

    /** How long Java's day is. */
    public static final int DAY_TICKS = 24000;

    /** The tick Java is at noon, which is where Bedrock's time of day starts. */
    public static final int NOON = 6000;

    /** How many channels a colour carries, before an alpha is put in front of it. */
    private static final int COLOUR_CHANNELS = 3;

    /**
     * The stops a field states, or nothing where it states none this can read.
     *
     * @param declared the field's own value, in any of the three shapes Bedrock writes it in
     */
    public static Keyframes tryFrom(JsonElement declared) {
        if (declared == null || declared.isJsonNull()) return null;

        Map<Integer, List<Float>> byTick = new LinkedHashMap<>();
        if (declared.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : declared.getAsJsonObject().entrySet()) {
                Float time = fraction(entry.getKey());
                List<Float> channels = channels(entry.getValue());
                if (time != null && channels != null) byTick.putIfAbsent(tickOf(time), channels);
            }
        } else {
            List<Float> channels = channels(declared);
            if (channels != null) byTick.put(0, channels);
        }
        if (byTick.isEmpty()) return null;

        List<Stop> stops = byTick.entrySet().stream()
            .map(entry -> new Stop(entry.getKey(), entry.getValue()))
            .sorted((left, right) -> Integer.compare(left.ticks(), right.ticks()))
            .toList();
        return new Keyframes(stops);
    }

    /** The tick Java is at a Bedrock time of day, which is a quarter of a day behind it. */
    public static int tickOf(float time) {
        int ticks = Math.round(time * DAY_TICKS) + NOON;
        return Math.floorMod(ticks, DAY_TICKS);
    }

    /**
     * The value at one tick, interpolated between the stops on either side of it.
     *
     * The day is a loop, so a tick before the first stop or after the last one falls between the two
     * across the join rather than off the end.
     */
    public List<Float> at(int ticks) {
        int moment = Math.floorMod(ticks, DAY_TICKS);
        if (stops.size() == 1) return stops.getFirst().channels();

        int next = 0;
        while (next < stops.size() && stops.get(next).ticks() <= moment) next++;

        Stop before = stops.get(Math.floorMod(next - 1, stops.size()));
        Stop after = stops.get(next % stops.size());

        int span = Math.floorMod(after.ticks() - before.ticks(), DAY_TICKS);
        int since = Math.floorMod(moment - before.ticks(), DAY_TICKS);
        float weight = span == 0 ? 0f : (float) since / span;
        return blend(before.channels(), after.channels(), weight);
    }

    private static List<Float> blend(List<Float> before, List<Float> after, float weight) {
        List<Float> mixed = new ArrayList<>(before.size());
        for (int channel = 0; channel < before.size(); channel++) {
            float low = before.get(channel);
            float high = channel < after.size() ? after.get(channel) : low;
            mixed.add(low + (high - low) * weight);
        }
        return List.copyOf(mixed);
    }

    /**
     * One value, as the channels it holds.
     *
     * A number is one channel. A colour is three, written either as an array of components or as the
     * hex string Bedrock uses everywhere else, and an array carrying an alpha behind them is read as
     * the three: Java's own sky attributes are opaque colours.
     */
    private static List<Float> channels(JsonElement declared) {
        if (declared.isJsonArray()) {
            JsonArray components = declared.getAsJsonArray();
            if (components.size() < COLOUR_CHANNELS) return null;

            List<Float> channels = new ArrayList<>(COLOUR_CHANNELS);
            for (int index = 0; index < COLOUR_CHANNELS; index++) {
                channels.add((float) Json.number(components.get(index), 0));
            }
            return List.copyOf(channels);
        }
        if (!declared.isJsonPrimitive()) return null;

        if (declared.getAsJsonPrimitive().isString()) {
            String text = declared.getAsString();
            int packed = at.ioexception.mcaddon.util.Json.colour(text);
            if (packed < 0) return null;

            return List.of((float) (packed >> 16 & 0xFF), (float) (packed >> 8 & 0xFF),
                (float) (packed & 0xFF));
        }
        return List.of((float) Json.number(declared, 0));
    }

    private static Float fraction(String key) {
        try {
            return Float.parseFloat(key);
        } catch (NumberFormatException notATime) {
            return null;
        }
    }
}
