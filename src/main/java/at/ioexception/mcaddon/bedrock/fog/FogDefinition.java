package at.ioexception.mcaddon.bedrock.fog;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.MojangCopy;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToDoubleFunction;

/**
 * One `fogs/*.json` file, as far as Java's renderer can carry it.
 *
 * Bedrock describes fog for each medium the camera can be in and, in a second block, a volumetric
 * fog with its own scattering ({@link Volumetric}). Java has one fog: a colour and the two distances
 * it fades between.
 * The `air` block is the fog drawn in the open and `water` the one drawn under water. `lava`,
 * `lava_resistance`, `powder_snow` and `weather` replace it while the camera is in that medium or
 * while precipitation falls at it.
 *
 * `render_distance_type` says whether the two distances are blocks or a multiple of the render
 * distance. The render distance belongs to the client, so the multiple travels and the client
 * resolves it.
 *
 * @param transition how the water fog clears after the camera goes under, or null to draw it at once
 * @param volumetric the `volumetric` block, or null where the file has none
 */
public record FogDefinition(String identifier, Medium air, Medium lava, Medium lavaResistance,
    Medium powderSnow, Medium weather, Medium water, Transition transition, Volumetric volumetric) {

    private static final String[] MEDIA = {"air", "lava", "lava_resistance", "powder_snow", "weather",
        "water"};

    /**
     * The bottom of Bedrock's fog stack, a definition the Bedrock client 1.26.65.1 builds in its code
     * (FINDINGS-RE 117.1). It states every medium, so every setting a place's fogs leave out ends here.
     * Its `transition_fog` is all nothing, which clears at once, the same as stating none.
     */
    public static final FogDefinition FALLBACK = new FogDefinition("", medium(0xABD2FF, 0.92f, 1f, true),
        medium(0x991A00, 0, 0.64f, false), medium(0x991A00, 2, 4, false), medium(0x9FBBC8, 0, 2, false),
        medium(0x666666, 0.23f, 0.7f, true), medium(0x44AFF5, 0, 15, false), null, new Volumetric(
            Map.of("air", Volumetric.Volume.FALLBACK_AIR.density(), "weather", Volumetric.Volume.FALLBACK_WEATHER,
                "water", new Volumetric.Density(1, false, 10000, 1000)),
            Map.of("air", Volumetric.Volume.FALLBACK_AIR.coefficients(),
                "weather", new Volumetric.Coefficients(new Vector3f(0.01811f, 0.01063f, 0.027953f),
                    new Vector3f(0.2f, 0.07874f, 0.083465f)),
                "water", new Volumetric.Coefficients(new Vector3f(0.1f), new Vector3f(0.1f))),
            Map.of("air", Volumetric.AIR_G, "water", 0.6f)));

    /**
     * One fog block: a colour and the two distances it fades between.
     *
     * A distance is blocks, or a multiple of the render distance until {@link #inBlocks} resolves it.
     */
    public record Medium(float red, float green, float blue, float start, float end,
        boolean scaledToRenderDistance) {

        static Medium tryFrom(JsonObject block) {
            if (block == null) return null;

            float[] colour = colour(block.get("fog_color"));
            return new Medium(colour[0], colour[1], colour[2], (float) Json.number(block, "fog_start", 0f),
                (float) Json.number(block, "fog_end", 1f),
                !Json.text(block, "render_distance_type", "render").equals("fixed"));
        }

        public Medium inBlocks(float renderDistanceBlocks) {
            return scaledToRenderDistance
                ? new Medium(red, green, blue, start * renderDistanceBlocks, end * renderDistanceBlocks,
                    false)
                : this;
        }

        /** This colour, fading between where `other` starts and ends. */
        public Medium reaching(Medium other) {
            return new Medium(red, green, blue, other.start, other.end, other.scaledToRenderDistance);
        }

        /** This medium, already in blocks, with its start and end times `share`. */
        public Medium scaled(float share) {
            return new Medium(red, green, blue, start * share, end * share, false);
        }

        /** Both must already be in blocks. A weight of one is `other`. */
        public Medium mix(Medium other, float weight) {
            return new Medium(lerp(red, other.red, weight), lerp(green, other.green, weight),
                lerp(blue, other.blue, weight), lerp(start, other.start, weight),
                lerp(end, other.end, weight), false);
        }

        /** The mean of these, every colour channel and distance alike. All must already be in blocks. */
        public static Medium mean(List<Medium> media) {
            return new Medium(mean(media, Medium::red), mean(media, Medium::green), mean(media, Medium::blue),
                mean(media, Medium::start), mean(media, Medium::end), false);
        }

        private static float mean(List<Medium> media, ToDoubleFunction<Medium> part) {
            return (float) media.stream().mapToDouble(part).average().orElseThrow();
        }

        JsonObject encode() {
            JsonObject json = new JsonObject();
            json.addProperty("red", red);
            json.addProperty("green", green);
            json.addProperty("blue", blue);
            json.addProperty("start", start);
            json.addProperty("end", end);
            json.addProperty("scaled", scaledToRenderDistance);
            return json;
        }

        static Medium decode(JsonObject json) {
            if (json == null) return null;

            return new Medium((float) Json.numberWithoutReport(json, "red", 1f),
                (float) Json.numberWithoutReport(json, "green", 1f),
                (float) Json.numberWithoutReport(json, "blue", 1f), (float) Json.numberWithoutReport(json, "start", 0f),
                (float) Json.numberWithoutReport(json, "end", 1f),
                json.has("scaled") && json.get("scaled").getAsBoolean());
        }

        private static float lerp(float from, float to, float weight) {
            return from + (to - from) * weight;
        }
    }

    /**
     * The `transition_fog` of a water block: the fog a camera going under water starts from, and how
     * far it has cleared toward the water block with time.
     *
     * The progress is read from the Bedrock client 1.26.65.1: it runs in a straight line from nothing
     * to `mid_percent` at `mid_seconds` and on to whole at `max_seconds`, never under `min_percent`. A
     * `mid_seconds` of nothing runs straight from nothing to whole over `max_seconds`, and a negative one,
     * or one not under `max_seconds`, is whole at once. A number left out takes the value all of
     * Mojang's own fogs state.
     */
    public record Transition(Medium initial, float minPercent, float midSeconds, float midPercent,
        float maxSeconds) {

        static Transition tryFrom(JsonObject water) {
            JsonObject body = water == null ? null : water.getAsJsonObject("transition_fog");
            Medium initial = body == null ? null : Medium.tryFrom(body.getAsJsonObject("init_fog"));
            if (initial == null) return null;

            return new Transition(initial, (float) Json.number(body, "min_percent", 0.25f),
                (float) Json.number(body, "mid_seconds", 5f), (float) Json.number(body, "mid_percent", 0.6f),
                (float) Json.number(body, "max_seconds", 30f));
        }

        public float progress(float seconds) {
            return Math.max(curve(seconds), minPercent);
        }

        private float curve(float seconds) {
            if (seconds >= maxSeconds || midSeconds >= maxSeconds || midSeconds < 0) return 1f;
            if (midSeconds == 0) return Math.clamp(seconds / maxSeconds, 0f, 1f);

            float first = Math.clamp(seconds / midSeconds, 0f, 1f);
            float second = Math.clamp((seconds - midSeconds) / (maxSeconds - midSeconds), 0f, 1f);
            return second + midPercent * (first - second);
        }

        /** The fog drawn this long after the camera went under, with `water` already in blocks. */
        public Medium after(float seconds, Medium water, float renderDistanceBlocks) {
            return initial.inBlocks(renderDistanceBlocks).mix(water, Math.clamp(progress(seconds), 0f, 1f));
        }

        JsonObject encode() {
            JsonObject json = new JsonObject();
            json.add("initial", initial.encode());
            json.addProperty("min", minPercent);
            json.addProperty("mid_seconds", midSeconds);
            json.addProperty("mid", midPercent);
            json.addProperty("max_seconds", maxSeconds);
            return json;
        }

        static Transition decode(JsonObject json) {
            if (json == null) return null;

            return new Transition(Medium.decode(json.getAsJsonObject("initial")),
                (float) Json.numberWithoutReport(json, "min", 0f),
                (float) Json.numberWithoutReport(json, "mid_seconds", 0f),
                (float) Json.numberWithoutReport(json, "mid", 1f),
                (float) Json.numberWithoutReport(json, "max_seconds", 0f));
        }
    }

    private static Medium medium(int rgb, float start, float end, boolean scaledToRenderDistance) {
        return new Medium((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f, start, end,
            scaledToRenderDistance);
    }

    /** The lava block, or the one for fire resistance while the camera entity has it. */
    public Medium lava(boolean fireResistant) {
        return fireResistant && lavaResistance != null ? lavaResistance : lava;
    }

    /** Null when the file names no fog block and no volumetric block, which leaves nothing to draw. */
    public static FogDefinition tryFrom(Path file) {
        try {
            JsonObject settings = Json.parseObject(file).getAsJsonObject("minecraft:fog_settings");
            if (settings == null) return null;

            JsonObject description = settings.getAsJsonObject("description");
            String identifier = description == null ? null : Json.text(description, "identifier", null);
            JsonObject distance = settings.getAsJsonObject("distance");
            Volumetric volumetric = Volumetric.tryFrom(settings.getAsJsonObject("volumetric"));
            if (identifier == null || distance == null && volumetric == null) return null;

            Medium[] media = new Medium[MEDIA.length];
            for (int i = 0; i < MEDIA.length; i++) {
                media[i] = distance == null ? null : Medium.tryFrom(distance.getAsJsonObject(MEDIA[i]));
            }
            FogDefinition fog = of(identifier, media,
                distance == null ? null : Transition.tryFrom(distance.getAsJsonObject("water")), volumetric);
            return volumetric == null && Arrays.stream(media).allMatch(Objects::isNull) ? null : fog;
        } catch (IOException | RuntimeException error) {
            McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
            return null;
        }
    }

    private static FogDefinition of(String identifier, Medium[] media, Transition transition,
        Volumetric volumetric) {
        return new FogDefinition(identifier, media[0], media[1], media[2], media[3], media[4], media[5],
            transition, volumetric);
    }

    /** Every fog a pack ships, by the identifier a `/fog` names. */
    public static Map<String, FogDefinition> readAll(BedrockPack pack) {
        Map<String, FogDefinition> fogs = new LinkedHashMap<>();
        for (Path file : pack.list("fogs", ".json")) {
            FogDefinition fog = tryFrom(file);
            if (fog != null) fogs.put(fog.identifier(), fog);
        }
        return fogs;
    }

    /** The identifiers of the pack's fog files that are copies of Mojang's own, unchanged. */
    public static Set<String> copiedFromMojang(BedrockPack pack) {
        Set<String> copied = new HashSet<>();
        for (Path file : pack.list("fogs", ".json")) {
            try {
                JsonObject settings = Json.parseObject(file).getAsJsonObject("minecraft:fog_settings");
                JsonObject description = settings == null ? null : settings.getAsJsonObject("description");
                String identifier = description == null ? null : Json.text(description, "identifier", null);
                if (identifier != null && MojangCopy.FOG.matches(identifier, settings)) copied.add(identifier);
            } catch (IOException | RuntimeException unreadable) {
                // `tryFrom` has already said why the file does not read.
            }
        }
        return copied;
    }

    public String encode() {
        JsonObject json = new JsonObject();
        json.addProperty("id", identifier);
        Medium[] media = {air, lava, lavaResistance, powderSnow, weather, water};
        for (int i = 0; i < media.length; i++) {
            if (media[i] != null) json.add(MEDIA[i], media[i].encode());
        }
        if (transition != null) json.add("transition", transition.encode());
        if (volumetric != null) json.add("volumetric", volumetric.encode());
        return json.toString();
    }

    /** Null for the message that says a player's fog stack has nothing left on it. */
    public static FogDefinition decode(String encoded) {
        if (encoded.isEmpty()) return null;

        JsonElement parsed = Json.parse(encoded);
        if (!parsed.isJsonObject()) return null;

        JsonObject json = parsed.getAsJsonObject();
        Medium[] media = new Medium[MEDIA.length];
        for (int i = 0; i < MEDIA.length; i++) {
            media[i] = Medium.decode(json.getAsJsonObject(MEDIA[i]));
        }
        return of(Json.text(json, "id", ""), media, Transition.decode(json.getAsJsonObject("transition")),
            Volumetric.decode(json.getAsJsonObject("volumetric")));
    }

    /**
     * Bedrock writes a colour as `#rrggbb` or as three numbers.
     *
     * The numbers are a fraction of full in the format's own examples, and a channel above one can
     * only have been written as a byte, so the two are told apart by what they hold.
     */
    private static float[] colour(JsonElement value) {
        if (value == null) return new float[] {1f, 1f, 1f};

        if (value.isJsonArray()) {
            JsonArray channels = value.getAsJsonArray();
            if (channels.size() < 3) return new float[] {1f, 1f, 1f};

            float[] read = new float[3];
            for (int i = 0; i < 3; i++) read[i] = (float) Json.number(channels.get(i), 0);
            boolean bytes = read[0] > 1f || read[1] > 1f || read[2] > 1f;
            for (int i = 0; i < 3; i++) read[i] = bytes ? read[i] / 255f : read[i];
            return read;
        }

        int packed = Integer.parseInt(value.getAsString().replace("#", ""), 16);
        return new float[] {(packed >> 16 & 0xFF) / 255f, (packed >> 8 & 0xFF) / 255f,
            (packed & 0xFF) / 255f};
    }
}
