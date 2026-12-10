package at.ioexception.mcaddon.bedrock.water;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleUnaryOperator;

/**
 * One `water/` settings collection: what a body of water holds, and how much of the biome's water
 * colour it takes.
 *
 * {@link #optics} turns the three particle concentrations into coefficients per block as the Bedrock
 * client does, which was read from the Bedrock client (1.26.65.1) by static analysis. Each
 * concentration term is a table of 101 knots over its documented range, read linearly between knots;
 * the knots follow the closed forms below. Chlorophyll is in mg per litre, read over 0 to 10, CDOM
 * over 4 to 15 (it absorbs nothing below 4), and sediment over 0 to 300.
 *
 * - Pure water absorbs (0.30197, 0.04553, 0.003) and scatters (0.00707, 0.01554, 0.03815).
 * - Chlorophyll absorbs (0.020961, 0.0358017, 0.21087) {@code chl^0.65} and scatters
 *   (0.254873, 0.3033, 0.37274) {@code chl^0.62}.
 * - CDOM absorbs (0.0308574, 0.125062, 0.419751) {@code (cdom - 4.0345)}, the first knot being nothing.
 * - Suspended sediment absorbs (0.00172998, 0.00536965, 0.0146605) per mg per litre. Its scattering
 *   table, (0.0179221, 0.0259612, 0.0399566) per mg per litre, is read with the chlorophyll value in
 *   Bedrock, so sediment never scatters and chlorophyll scatters that much more. This is matched.
 * - `biome_water_color_contribution` `p` adds `p` to every channel's scattering and `9 p` to its
 *   absorption: the client divides `p` by a colour that its loaders leave at nothing, held to 0.1,
 *   so the contribution is a grey medium of albedo 0.1.
 *
 * A concentration a file leaves out is the client's default: chlorophyll 0.5, CDOM 0.5 and sediment 1.
 * A concentration outside the range Mojang documents is brought inside it, as is every number of the
 * waves and the caustics, which only the Bedbug Vibrant shader pack draws.
 *
 * @param contribution how much of the biome's water colour tints the water, `biome_water_color_contribution`
 */
public record WaterSettings(String identifier, float cdom, float chlorophyll, float suspendedSediment,
    float contribution, Waves waves, Caustics caustics) {

    /**
     * The surface's waves. A field left out takes the value the Minecraft Wiki gives as Bedrock's
     * default, which Mojang's ocean example repeats. `direction_increment` and `sampleWidth` are not
     * read, because Bedrock's water shader turns each octave by a fixed 1.399 radians and works its
     * normal out without a sample width.
     */
    public record Waves(boolean enabled, float depth, float frequency, float frequencyScaling, float mix,
        float octaves, float pull, float shape, float speed, float speedScaling) {

        public static final Waves DEFAULT = new Waves(false, 1, 1, 1.2f, 0.2f, 28, 0.38f, 1.5f, 2, 1.03f);

        static Waves tryFrom(JsonObject body) {
            if (body == null) return DEFAULT;
            return new Waves(body.has("enabled") ? body.get("enabled").getAsBoolean() : DEFAULT.enabled,
                within(body, "depth", DEFAULT.depth, 0, 3),
                within(body, "frequency", DEFAULT.frequency, 0.01f, 3),
                within(body, "frequency_scaling", DEFAULT.frequencyScaling, 0, 2),
                within(body, "mix", DEFAULT.mix, 0, 1),
                (float) Math.floor(within(body, "octaves", DEFAULT.octaves, 1, 30)),
                within(body, "pull", DEFAULT.pull, -1, 1),
                within(body, "shape", DEFAULT.shape, 1, 10),
                within(body, "speed", DEFAULT.speed, 0.01f, 10),
                within(body, "speed_scaling", DEFAULT.speedScaling, 0, 2));
        }
    }

    /**
     * The light the surface throws on what lies under it. A field left out takes the Minecraft Wiki's
     * default. `texture` names a vertical strip of square frames in the pack; with none, Bedrock
     * draws a texture of its own, which is not shipped here, and Bedbug draws its own in its place.
     */
    public record Caustics(boolean enabled, float frameLength, float power, float scale, String texture) {

        public static final Caustics DEFAULT = new Caustics(true, 0.09f, 1, 0.5f, null);

        static Caustics tryFrom(JsonObject body) {
            if (body == null) return DEFAULT;
            String texture = Json.text(body, "texture", "");
            return new Caustics(!body.has("enabled") || body.get("enabled").getAsBoolean(),
                within(body, "frame_length", DEFAULT.frameLength, 0.01f, 5), within(body, "power", DEFAULT.power, 1, 6),
                within(body, "scale", DEFAULT.scale, 0.1f, 5), texture.isBlank() ? null : texture);
        }
    }

    /** The file name Bedrock reserves for the collection every unnamed biome takes. */
    public static final String WHOLE_WORLD_FILE = "water.json";

    static final float[] PURE_WATER_ABSORPTION = {0.3019707f, 0.0455319f, 0.003f};
    static final float[] PURE_WATER_SCATTERING = {0.00706993f, 0.01553689f, 0.0381471f};
    static final float[] CHLOROPHYLL_ABSORPTION = {0.020961f, 0.0358017f, 0.21087f};
    static final float[] CHLOROPHYLL_SCATTERING = {0.254873f, 0.3033f, 0.37274f};
    static final float[] CDOM_ABSORPTION = {0.0308574f, 0.125062f, 0.419751f};
    static final float[] SEDIMENT_ABSORPTION = {0.00172998f, 0.00536965f, 0.0146605f};
    static final float[] SEDIMENT_SCATTERING = {0.0179221f, 0.0259612f, 0.0399566f};
    /** The colour the client divides the contribution by: nothing, held to its least, 0.1. */
    static final float UNSET_COLOUR = 0.1f;

    /**
     * The water a biome takes where no pack names one, as Mojang's `minecraft:default_water` states it:
     * no particles and no contribution.
     */
    public static final WaterSettings PURE = new WaterSettings("minecraft:default_water", 0, 0, 0, 0, Waves.DEFAULT,
        Caustics.DEFAULT);

    /** What is drawn from 26 on, the waves and the caustics by the Bedbug Vibrant shader pack. */
    private static final Set<String> READ = Set.of("particle_concentrations", "biome_water_color_contribution",
        "waves", "caustics");

    /** What every settings file carries about itself rather than about the renderer. */
    private static final Set<String> ABOUT_ITSELF = Set.of("format_version", "description");

    /** Every collection the resource pack ships, by identifier. */
    public static Map<String, WaterSettings> readAll(BedrockPack pack) {
        Map<String, WaterSettings> found = new LinkedHashMap<>();
        for (Path file : pack.list("water", ".json")) {
            try {
                WaterSettings settings = tryFrom(Json.parseObject(file).getAsJsonObject("minecraft:water_settings"));
                if (settings != null) found.put(settings.identifier(), settings);
            } catch (IOException | RuntimeException error) {
                McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
            }
        }
        return found;
    }

    /**
     * The identifier of the collection in the file Bedrock gives every biome that names none, or
     * null where the pack ships no such file.
     */
    public static String wholeWorld(BedrockPack pack) {
        if (!pack.has("water/" + WHOLE_WORLD_FILE)) return null;

        try {
            WaterSettings settings = tryFrom(Json.parseObject(pack.file("water/" + WHOLE_WORLD_FILE))
                .getAsJsonObject("minecraft:water_settings"));
            return settings == null ? null : settings.identifier();
        } catch (IOException | RuntimeException error) {
            return null;
        }
    }

    /** Names every setting the pack's water files carry that is not drawn: before 26 everything. */
    public static void report(BedrockPack pack) {
        for (Path file : pack.list("water", ".json")) {
            try {
                JsonObject body = Json.parseObject(file).getAsJsonObject("minecraft:water_settings");
                if (body == null) continue;

                body.keySet().stream().filter(name -> !ABOUT_ITSELF.contains(name))
                    .filter(name -> !drawn(name))
                    .forEach(name -> pack.gaps().unsupported("water " + name));
            } catch (IOException | RuntimeException error) {
                McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
            }
        }
    }

    private static boolean drawn(String setting) {
        //? if >=26 {
        return READ.contains(setting);
        //?} else {
        /*return false;
        *///?}
    }

    static WaterSettings tryFrom(JsonObject body) {
        JsonObject description = body == null ? null : body.getAsJsonObject("description");
        String identifier = description == null ? null : Json.text(description, "identifier", null);
        if (identifier == null) return null;

        JsonObject particles = object(body, "particle_concentrations");
        if (particles == null) particles = new JsonObject();
        return new WaterSettings(identifier, within(particles, "cdom", 0.5f, 0, 15),
            within(particles, "chlorophyll", 0.5f, 0, 10), within(particles, "suspended_sediment", 1, 0, 300),
            within(body, "biome_water_color_contribution", 0, 0, 1), Waves.tryFrom(object(body, "waves")),
            Caustics.tryFrom(object(body, "caustics")));
    }

    private static JsonObject object(JsonObject body, String key) {
        return body.has(key) && body.get(key).isJsonObject() ? body.getAsJsonObject(key) : null;
    }

    private static float within(JsonObject body, String key, float fallback, float least, float most) {
        return Math.clamp((float) Json.number(body, key, fallback), least, most);
    }

    /** What this water holds, as coefficients per block. */
    public WaterOptics optics() {
        float chlorophyllAbsorbed = table(chlorophyll, 10, concentration -> Math.pow(concentration, 0.65));
        float chlorophyllScattered = table(chlorophyll, 10, concentration -> Math.pow(concentration, 0.62));
        float cdomAbsorbed = table(cdom - 4, 11, aboveFour -> aboveFour <= 0 ? 0 : aboveFour - 0.0345);
        float sedimentAbsorbed = table(suspendedSediment, 300, concentration -> concentration);
        float sedimentScattered = table(chlorophyll, 300, concentration -> concentration);
        float[] absorption = new float[3];
        float[] scattering = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            absorption[channel] = PURE_WATER_ABSORPTION[channel]
                + CHLOROPHYLL_ABSORPTION[channel] * chlorophyllAbsorbed
                + CDOM_ABSORPTION[channel] * cdomAbsorbed
                + SEDIMENT_ABSORPTION[channel] * sedimentAbsorbed
                + contribution * (1 / UNSET_COLOUR - 1);
            scattering[channel] = PURE_WATER_SCATTERING[channel]
                + CHLOROPHYLL_SCATTERING[channel] * chlorophyllScattered
                + SEDIMENT_SCATTERING[channel] * sedimentScattered
                + contribution;
        }
        return WaterOptics.of(absorption, scattering);
    }

    /** One of Bedrock's tables: `knots` sampled at 101 knots across `range` and read linearly between two. */
    private static float table(float value, float range, DoubleUnaryOperator knots) {
        float index = Math.clamp(value / range, 0f, 1f) * 100;
        int knot = (int) Math.min(index, 99);
        float past = index - knot;
        return (float) ((1 - past) * knots.applyAsDouble(knot * range / 100)
            + past * knots.applyAsDouble((knot + 1) * range / 100));
    }
}
