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

/**
 * One `water/` settings collection: what a body of water holds, and how much of the biome's water
 * colour it takes.
 *
 * Bedrock turns the three particle concentrations into the coefficients its shaders take on the
 * CPU, by a model Mojang does not publish. {@link #optics} is a bio-optical model of natural water
 * built from published measurements, at 650, 550 and 450 nm for red, green and blue:
 *
 * - Pure water absorbs as Pope and Fry (1997) measured, 0.340, 0.0565 and 0.00922 per metre, and
 *   scatters `0.00288 (lambda / 500)^-4.32` per metre (Morel 1974).
 * - Chlorophyll absorbs `A Chl^E` per metre, with `A` and `E` from Bricaud et al. (1998) as tabulated
 *   for Mobley's Case 1 IOP model in the Ocean Optics Web Book, and scatters
 *   `0.30 Chl^0.62 (550 / lambda)` (Morel and Maritorena 2001). The concentration is read in mg per
 *   cubic metre: Mojang's range of 0 to 10 and its own ocean example of 0.5 describe natural water in
 *   that unit, where in mg per litre 0.5 would be a hundred times the densest bloom.
 * - CDOM is read as dissolved organic carbon in mg per litre, whose range of 0 to 15 is that of
 *   natural water. It absorbs `0.868 DOC exp(-0.014 (lambda - 440))` per metre: the change of the
 *   absorption at 440 nm with dissolved carbon over 434 lakes (Brezonik et al. 2019), without that
 *   fit's intercept so clear water stays clear, and the spectral slope of Bricaud, Morel and Prieur
 *   (1981). It scatters nothing.
 * - Suspended sediment in mg per litre, which is grams per cubic metre, absorbs
 *   `0.05 SPM exp(-0.012 (lambda - 443))`, the middle of the mass specific absorption Babin et al.
 *   (2003) found for European coastal waters and their slope, and scatters `0.51 SPM (555 / lambda)`,
 *   their mean for coastal waters with the spectral exponent of a Junge size distribution of 4.
 *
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
     * draws a texture of its own, which this mod does not ship.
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

    /** Red, green and blue, in nanometres. */
    static final float[] WAVELENGTHS = {650, 550, 450};

    static final float[] PURE_WATER_ABSORPTION = {0.340f, 0.0565f, 0.00922f};
    static final float[] CHLOROPHYLL_A = {0.0103f, 0.0118f, 0.0479f};
    static final float[] CHLOROPHYLL_E = {0.8142f, 0.8385f, 0.6151f};
    static final float CDOM_PER_CARBON = 0.868f;
    static final float SEDIMENT_ABSORPTION = 0.05f;
    static final float SEDIMENT_SCATTERING = 0.51f;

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
        return new WaterSettings(identifier, within(particles, "cdom", 0, 0, 15),
            within(particles, "chlorophyll", 0, 0, 10), within(particles, "suspended_sediment", 0, 0, 300),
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
        float[] absorption = new float[3];
        float[] scattering = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            float wavelength = WAVELENGTHS[channel];
            absorption[channel] = PURE_WATER_ABSORPTION[channel]
                + (chlorophyll <= 0 ? 0
                    : CHLOROPHYLL_A[channel] * (float) Math.pow(chlorophyll, CHLOROPHYLL_E[channel]))
                + CDOM_PER_CARBON * cdom * (float) Math.exp(-0.014 * (wavelength - 440))
                + SEDIMENT_ABSORPTION * suspendedSediment * (float) Math.exp(-0.012 * (wavelength - 443));
            scattering[channel] = 0.00288f * (float) Math.pow(wavelength / 500, -4.32)
                + 0.30f * (float) Math.pow(chlorophyll, 0.62) * (550 / wavelength)
                + SEDIMENT_SCATTERING * suspendedSediment * (555 / wavelength);
        }
        return WaterOptics.of(absorption, scattering);
    }
}
