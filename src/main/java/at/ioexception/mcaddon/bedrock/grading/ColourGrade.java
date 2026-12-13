package at.ioexception.mcaddon.bedrock.grading;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One `color_grading/` settings collection: how a biome grades the finished frame.
 *
 * Each of the three tonal bands states a contrast, saturation, gain, offset and gamma per channel;
 * the midtones apply everywhere and the shadows and highlights only once switched on, below
 * `shadowsMax` and above `highlightsMin` times the average luminance. The temperature is a white
 * balance from the 6500 K of daylight to a Planckian white ({@link WhiteBalance}), built into the
 * matrix Bedrock's shader applies.
 *
 * Bedrock grades a frame of scene light, exposes it and tone maps it into range; {@link AutoExposure}
 * says what scene light Java's frame stands for. A file naming no operator takes the one its whole
 * world collection names ({@link #uniforms(String)}), and with none there it is graded the way
 * Bedrock's shader does with its tone mapper off, on Java's own light.
 *
 * @param toneMapping the operator the file names, or null
 */
public record ColourGrade(Band shadows, Band midtones, Band highlights, float shadowsMax,
    float highlightsMin, boolean temperatureOn, float kelvin, boolean whiteBalance, String toneMapping) {

    public static final ColourGrade NONE = new ColourGrade(Band.OFF, Band.IDENTITY, Band.OFF,
        EngineValues.DEFAULT_EDGE, EngineValues.DEFAULT_EDGE, false, 6500f, true, null);

    /** The file name Bedrock reserves for the collection every unnamed biome takes. */
    public static final String WHOLE_WORLD_FILE = "color_grading.json";

    /** One band's five settings, each a factor per channel. */
    public record Band(boolean on, float[] contrast, float[] saturation, float[] gain, float[] offset,
        float[] gamma) {
        static final Band IDENTITY = new Band(true, new float[] {1, 1, 1}, new float[] {1, 1, 1},
            new float[] {1, 1, 1}, new float[] {0, 0, 0}, new float[] {2.2f, 2.2f, 2.2f});
        static final Band OFF = new Band(false, IDENTITY.contrast, IDENTITY.saturation, IDENTITY.gain,
            IDENTITY.offset, IDENTITY.gamma);

        static Band tryFrom(JsonObject body, boolean midtones) {
            if (body == null) return midtones ? IDENTITY : OFF;

            return new Band(midtones || Json.bool(body, "enabled", false),
                channels(body, "contrast", IDENTITY.contrast), channels(body, "saturation", IDENTITY.saturation),
                channels(body, "gain", IDENTITY.gain), channels(body, "offset", IDENTITY.offset),
                channels(body, "gamma", IDENTITY.gamma));
        }

        private static float[] channels(JsonObject body, String key, float[] fallback) {
            if (!body.has(key) || !body.get(key).isJsonArray()) return fallback;

            JsonArray values = body.getAsJsonArray(key);
            float[] read = fallback.clone();
            for (int i = 0; i < Math.min(3, values.size()); i++) {
                read[i] = (float) Json.number(values.get(i), 0);
            }
            return read;
        }
    }

    /** Every collection the resource pack ships, by identifier. */
    public static Map<String, ColourGrade> readAll(BedrockPack pack) {
        Map<String, ColourGrade> found = new LinkedHashMap<>();
        for (Path file : pack.list("color_grading", ".json")) {
            try {
                JsonObject body = Json.parseObject(file).getAsJsonObject("minecraft:color_grading_settings");
                String identifier = identifier(body);
                if (identifier != null) found.put(identifier, tryFrom(body));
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
        if (!pack.has("color_grading/" + WHOLE_WORLD_FILE)) return null;

        try {
            return identifier(Json.parseObject(pack.file("color_grading/" + WHOLE_WORLD_FILE))
                .getAsJsonObject("minecraft:color_grading_settings"));
        } catch (IOException | RuntimeException error) {
            return null;
        }
    }

    private static String identifier(JsonObject body) {
        JsonObject description = body == null ? null : body.getAsJsonObject("description");
        return description == null ? null : Json.text(description, "identifier", null);
    }

    static ColourGrade tryFrom(JsonObject body) {
        JsonObject grading = body.has("color_grading") && body.get("color_grading").isJsonObject()
            ? body.getAsJsonObject("color_grading") : new JsonObject();
        JsonObject shadows = grading.getAsJsonObject("shadows");
        JsonObject highlights = grading.getAsJsonObject("highlights");
        JsonObject temperature = grading.getAsJsonObject("temperature");
        JsonObject toneMapping = body.getAsJsonObject("tone_mapping");

        return new ColourGrade(Band.tryFrom(shadows, false), Band.tryFrom(grading.getAsJsonObject("midtones"), true),
            Band.tryFrom(highlights, false),
            edge(shadows, "shadowsMax"), edge(highlights, "highlightsMin"),
            temperature != null && Json.bool(temperature, "enabled", false),
            temperature == null ? 6500f : (float) Json.number(temperature, "temperature", 6500),
            temperature == null || !"color_temperature".equals(Json.text(temperature, "type", "white_balance")),
            toneMapping == null ? null : Json.text(toneMapping, "operator", null));
    }

    private static float edge(JsonObject band, String key) {
        return band == null ? EngineValues.DEFAULT_EDGE : (float) Json.number(band, key, EngineValues.DEFAULT_EDGE);
    }

    /** Names what a pack wrote that the grading pass does not apply. */
    public void report() {
        //? if <26 {
        /*GapReport.current().unsupported("color grading (needs 26 or newer)");
        *///?}
        if (toneMapping != null && ToneMapper.tryFrom(toneMapping) == null) {
            GapReport.current().unsupported("color grading tone_mapping " + toneMapping);
        }
    }

    public GradeUniforms uniforms() {
        return uniforms(null);
    }

    /**
     * The block this grade is drawn with.
     *
     * Bedrock tone maps every frame under Vibrant Visuals, and Mojang names an operator only in its
     * whole world collection, so a biome's collection naming none takes that one's.
     *
     * @param wholeWorldOperator the operator the whole world collection names, or null
     */
    public GradeUniforms uniforms(String wholeWorldOperator) {
        float[] values = new float[GradeUniforms.ROWS * 4];
        Band[] bands = {shadows, midtones, highlights};
        for (int band = 0; band < 3; band++) {
            put(values, GradeUniforms.CONTRAST + band, bands[band].contrast(), bands[band].on());
            put(values, GradeUniforms.SATURATION + band, bands[band].saturation(), bands[band].on());
            put(values, GradeUniforms.GAIN + band, bands[band].gain(), bands[band].on());
            put(values, GradeUniforms.OFFSET + band, bands[band].offset(), bands[band].on());
            put(values, GradeUniforms.GAMMA + band, bands[band].gamma(), bands[band].on());
        }

        GradeUniforms.putTemperature(values, temperatureMatrix());
        put(values, GradeUniforms.MISC, new float[] {EngineValues.CONTRAST_PIVOT, highlightsMin, shadowsMax}, false);
        values[GradeUniforms.MISC * 4 + 3] = EngineValues.MIDDLE_GREY;
        ToneMapper mapper = ToneMapper.tryFrom(toneMapping == null ? wholeWorldOperator : toneMapping);
        put(values, GradeUniforms.TONE_MAPPER, new float[] {mapper == null ? -1 : mapper.ordinal(),
            EngineValues.MIN_WHITE_POINT, AutoExposure.WHITE_POINT}, false);
        values[GradeUniforms.TONE_MAPPER * 4 + 3] = AutoExposure.COMPENSATION;
        put(values, GradeUniforms.CURVE, new float[] {EngineValues.GENERIC_CONTRAST, EngineValues.GENERIC_SCALE,
            EngineValues.GENERIC_OFFSET}, false);
        values[GradeUniforms.CURVE * 4 + 3] = EngineValues.GENERIC_CROSSTALK;
        put(values, GradeUniforms.EXPOSURE, new float[] {EngineValues.GENERIC_CROSS_SATURATION,
            AutoExposure.REFERENCE, AutoExposure.MIN_AVERAGE}, false);
        values[GradeUniforms.EXPOSURE * 4 + 3] = AutoExposure.MAX_AVERAGE;
        return new GradeUniforms(values, temperatureOn ? new WhiteBalance(kelvin, whiteBalance) : null);
    }

    private static void put(float[] values, int row, float[] rgb, boolean on) {
        System.arraycopy(rgb, 0, values, row * 4, 3);
        values[row * 4 + 3] = on ? 1 : 0;
    }

    /** The white balance as one matrix over linear sRGB, rows by columns ({@link WhiteBalance#matrix}). */
    float[][] temperatureMatrix() {
        return temperatureOn ? new WhiteBalance(kelvin, whiteBalance).matrix() : WhiteBalance.IDENTITY;
    }
}
