package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.grading.AutoExposure;
import at.ioexception.mcaddon.bedrock.grading.EngineValues;
import at.ioexception.mcaddon.bedrock.grading.ToneMapper;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One `atmospherics/` file: the colours of Bedrock's sky and the terms it scatters light with.
 *
 * The conversion writes the two colours into the overworld's timeline, the zenith as `SKY_COLOR` and
 * the horizon as the band Java paints around the sun, because the horizon itself is the fog colour in
 * Java and that is what a pack's own `fogs/` files state. From 26 the client can draw the sky from
 * the whole scattering model instead ({@link #at}), which is the Vibrant Visuals sky scattering
 * option.
 *
 * The scattering is Bedrock's deferred shading sky term: a rayleigh term over the zenith colour
 * blended into the horizon colour below `horizon_blend_stops.start`, lit by each orbital light with
 * a phase of three quarters of one plus the squared cosine, and a mie lobe on the horizon colour
 * below `mie_start`, shaped by `sun_glare_shape`. A field a file leaves out takes the value in
 * {@link #DEFAULTS}.
 */
public record AtmosphereDefinition(String identifier, Keyframes zenithColour,
    Keyframes horizonColour, Keyframes blendMin, Keyframes blendStart, Keyframes mieStart,
    Keyframes blendMax, Keyframes rayleighStrength, Keyframes sunMieStrength,
    Keyframes moonMieStrength, Keyframes sunGlareShape) {

    /** The settings collection Bedrock gives every biome that names no other. */
    public static final String WHOLE_WORLD = "minecraft:default_atmospherics";

    /**
     * What a field the file leaves out reads as: `min`, `start`, `mie_start` and `max`, then the
     * rayleigh, sun mie, moon mie and glare shape terms.
     */
    static final float[] DEFAULTS = {0f, 0.5f, 0.75f, 0.25f, 10f, 0f, 0f, 0f};

    /** Every field an atmospherics file may carry, whether this converts it or names it. */
    private static final Set<String> KNOWN = Set.of("format_version", "description",
        "sky_zenith_color", "sky_horizon_color", "horizon_blend_stops", "rayleigh_strength",
        "sun_mie_strength", "moon_mie_strength", "sun_glare_shape");

    /** The `1 / 4 pi` both of Bedrock's scattering terms are divided by. */
    private static final float INVERSE_FOUR_PI = (float) (1 / (4 * Math.PI));

    /**
     * The directions whose light stands for the frame Bedrock exposes by: straight up and the
     * horizon on each of the four sides.
     */
    private static final float[][] AVERAGED = {{0, 1, 0}, {0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}};

    /**
     * The compensation the sky is exposed with. The lighting file's lux have no published tie to
     * the luminance Bedrock's clamps are in; six shows the noon sky Mojang's own files paint where
     * Bedrock's screenshot of a noon sky stands on screen.
     */
    private static final float COMPENSATION = 6;

    /** The least average the exposure is taken from, so a sky lit by almost nothing stays dark. */
    private static final float LEAST_AVERAGE = 1;

    /** The light a direction scatters toward the eye, split into the two terms, in linear light. */
    public record Scattered(float[] rayleigh, float[] mie) {
        public float[] total() {
            return new float[] {rayleigh[0] + mie[0], rayleigh[1] + mie[1], rayleigh[2] + mie[2]};
        }

        /** How much of the light's luminance the mie lobe gives, from nought to one. */
        public float mieShare() {
            float all = luminance(total());
            return all <= 0 ? 0 : Math.clamp(luminance(mie) / all, 0f, 1f);
        }
    }

    /** Every atmospheric settings collection the resource pack ships, by identifier. */
    public static Map<String, AtmosphereDefinition> readAll(BedrockPack pack) {
        return pack.parsed(AtmosphereDefinition.class.getName(), () -> {
            Map<String, AtmosphereDefinition> found = new LinkedHashMap<>();

            for (Path file : pack.list("atmospherics", ".json")) {
                try {
                    JsonObject root = Json.parseObject(file);
                    if (copiesMojang(root)) continue;
                    AtmosphereDefinition atmosphere = tryFrom(root);
                    if (atmosphere == null) continue;
                    atmosphere.report(root.getAsJsonObject("minecraft:atmosphere_settings"));
                    found.put(atmosphere.identifier(), atmosphere);
                } catch (IOException | RuntimeException error) {
                    McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
                }
            }
            return Collections.unmodifiableMap(found);
        });
    }

    /** Names what the file states that nothing draws on this version. */
    private void report(JsonObject body) {
        body.keySet().stream().filter(name -> !KNOWN.contains(name))
            .forEach(name -> GapReport.current().unsupported("atmospherics " + name));
        //? if <26 {
        /*List.of("horizon_blend_stops", "rayleigh_strength", "sun_mie_strength", "moon_mie_strength",
            "sun_glare_shape").stream().filter(body::has).forEach(name -> GapReport.current().unsupported(
            "atmospherics " + name + ", a term of the scattering model Java draws no sky with"));
        if (!wholeWorld()) {
            GapReport.current().unsupported("atmospherics one biome names, which Java gives a dimension");
        }
        *///?}
    }

    /**
     * Whether the file is one of Mojang's own copied unchanged, which leaves the game's own
     * sky as it is.
     */
    private static boolean copiesMojang(JsonObject root) {
        JsonObject body = root.getAsJsonObject("minecraft:atmosphere_settings");
        JsonObject description = body == null ? null : body.getAsJsonObject("description");
        String identifier = description == null ? null : Json.text(description, "identifier", null);
        return identifier != null && MojangCopy.ATMOSPHERICS.leftToJava(identifier, body);
    }

    /** One file, or nothing where it carries no atmospheric settings collection. */
    public static AtmosphereDefinition tryFrom(JsonObject root) {
        JsonObject body = root.getAsJsonObject("minecraft:atmosphere_settings");
        if (body == null) return null;

        JsonObject description = body.getAsJsonObject("description");
        String identifier = description == null ? null : Json.text(description, "identifier", null);
        if (identifier == null) return null;

        JsonObject stops = body.has("horizon_blend_stops") && body.get("horizon_blend_stops").isJsonObject()
            ? body.getAsJsonObject("horizon_blend_stops") : new JsonObject();
        return new AtmosphereDefinition(identifier, Keyframes.tryFrom(body.get("sky_zenith_color")),
            Keyframes.tryFrom(body.get("sky_horizon_color")), Keyframes.tryFrom(stops.get("min")),
            Keyframes.tryFrom(stops.get("start")), Keyframes.tryFrom(stops.get("mie_start")),
            Keyframes.tryFrom(stops.get("max")), Keyframes.tryFrom(body.get("rayleigh_strength")),
            Keyframes.tryFrom(body.get("sun_mie_strength")), Keyframes.tryFrom(body.get("moon_mie_strength")),
            Keyframes.tryFrom(body.get("sun_glare_shape")));
    }

    /**
     * Whether these settings paint the whole world's sky rather than one biome's.
     *
     * Bedrock hands a biome the collection its `minecraft:atmosphere_identifier` names and this one
     * to every biome that names nothing, which is what makes this the only one the conversion writes:
     * Java hangs a timeline off a `DimensionType` and a biome carries constants alone.
     */
    public boolean wholeWorld() {
        return WHOLE_WORLD.equals(identifier);
    }

    /** Whether the file states a colour for the scattering to work from at all. */
    public boolean coloured() {
        return zenithColour != null || horizonColour != null;
    }

    /**
     * The sky at one moment of Java's day, lit by these two lights, in Bedrock's own units.
     *
     * @param ticks the moment of Java's day the curves are read at
     */
    public Sky at(int ticks, LightingDefinition.Orbital sun, LightingDefinition.Orbital moon) {
        float[] values = scalars(ticks);
        return new Sky(linear(zenithColour != null ? zenithColour : horizonColour, ticks),
            linear(horizonColour != null ? horizonColour : zenithColour, ticks),
            new float[] {values[0], values[1], values[2], values[3]},
            new float[] {values[4], values[5], values[6], values[7]}, sun, moon);
    }

    /**
     * Bedrock's sky term at one moment: the two colours in linear light, the blend stops `min`,
     * `start`, `mie_start` and `max`, the rayleigh, sun mie, moon mie and glare shape terms, and the
     * two lights. Bedrock blends these settings between biomes and draws the term in every direction
     * the frame looks, which `sky_scattering.glsl` does on the client with the same arithmetic.
     */
    public record Sky(float[] zenith, float[] horizon, float[] stops, float[] terms,
        LightingDefinition.Orbital sun, LightingDefinition.Orbital moon) {

        /** The light the sky scatters toward the eye from one direction of length one. */
        public Scattered scatter(float[] view) {
            float min = stops[0];
            float max = stops[3];
            float rayleighHeight = cube(1 - smoothstep(min - max, stops[1], view[1]));
            float mieHeight = cube(1 - smoothstep(min - max, stops[2] - max, view[1]));
            float sunCosine = sun.towards(view);
            float moonCosine = moon.towards(view);
            float phase = sun.intensity() * 0.75f * (1 + sunCosine * sunCosine)
                + moon.intensity() * 0.75f * (1 + moonCosine * moonCosine);
            float rayleighScale = terms[0] * INVERSE_FOUR_PI * phase;
            float sunLobe = lobe(sunCosine, terms[3]) * sun.intensity() * terms[1];
            float moonLobe = lobe(moonCosine, terms[3]) * moon.intensity() * terms[2];

            float[] rayleigh = new float[3];
            float[] mie = new float[3];
            for (int channel = 0; channel < 3; channel++) {
                rayleigh[channel] = (zenith[channel] + (horizon[channel] - zenith[channel]) * rayleighHeight)
                    * rayleighScale;
                mie[channel] = horizon[channel] * mieHeight * INVERSE_FOUR_PI
                    * (sun.colour()[channel] * sunLobe + moon.colour()[channel] * moonLobe);
            }
            return new Scattered(rayleigh, mie);
        }

        /**
         * What one unit of this sky's light is exposed by before `generic` shows it.
         *
         * Bedrock exposes its frame by the middle grey over the frame's clamped average luminance. Its
         * frame at dusk is darkened with the sky, where Java's terrain keeps its own light, so the sky
         * is exposed by its own average instead: the log average across {@link #AVERAGED}, held to
         * Bedrock's top clamp and to no less than {@link #LEAST_AVERAGE}.
         */
        public float exposure() {
            double logs = 0;
            for (float[] view : AVERAGED) {
                logs += Math.log(Math.max(luminance(scatter(view).total()), Float.MIN_NORMAL));
            }
            float average = Math.clamp((float) Math.exp(logs / AVERAGED.length), LEAST_AVERAGE,
                AutoExposure.MAX_AVERAGE);
            return EngineValues.MIDDLE_GREY * COMPENSATION / average;
        }

        /** The uniform block `sky_scattering.glsl` declares, with the exposure and the share drawn. */
        public ByteBuffer write(ByteBuffer buffer, float exposure, float drawn) {
            row(buffer, zenith, exposure);
            row(buffer, horizon, drawn);
            buffer.putFloat(stops[0]).putFloat(stops[1]).putFloat(stops[2]).putFloat(stops[3]);
            buffer.putFloat(terms[0]).putFloat(terms[1]).putFloat(terms[2]).putFloat(terms[3]);
            row(buffer, sun.direction(), sun.intensity());
            row(buffer, sun.colour(), 0);
            row(buffer, moon.direction(), moon.intensity());
            row(buffer, moon.colour(), 0);
            buffer.putFloat(EngineValues.GENERIC_CONTRAST).putFloat(EngineValues.GENERIC_SCALE)
                .putFloat(EngineValues.GENERIC_OFFSET).putFloat(EngineValues.GENERIC_CROSSTALK);
            buffer.putFloat(EngineValues.GENERIC_CROSS_SATURATION).putFloat(0).putFloat(0).putFloat(0);
            return buffer;
        }

        private static void row(ByteBuffer buffer, float[] value, float fourth) {
            buffer.putFloat(value[0]).putFloat(value[1]).putFloat(value[2]).putFloat(fourth);
        }

        /** Sums skies by weight, the way Bedrock blends the settings of the biomes around the camera. */
        public static final class Blend {
            private final float[] zenith = new float[3];
            private final float[] horizon = new float[3];
            private final float[] stops = new float[4];
            private final float[] terms = new float[4];
            private final float[][] lights = new float[6][3];
            private final float[] intensities = new float[2];
            private float total;

            public void add(Sky sky, float weight) {
                total += weight;
                for (int index = 0; index < 4; index++) {
                    if (index < 3) {
                        zenith[index] += sky.zenith[index] * weight;
                        horizon[index] += sky.horizon[index] * weight;
                        lights[0][index] += sky.sun.direction()[index] * weight;
                        lights[1][index] += sky.sun.colour()[index] * weight;
                        lights[2][index] += sky.moon.direction()[index] * weight;
                        lights[3][index] += sky.moon.colour()[index] * weight;
                    }
                    stops[index] += sky.stops[index] * weight;
                    terms[index] += sky.terms[index] * weight;
                }
                intensities[0] += sky.sun.intensity() * weight;
                intensities[1] += sky.moon.intensity() * weight;
            }

            /** The blend, or nothing where no sky was added. */
            public Sky result() {
                if (total <= 0) return null;
                return new Sky(divided(zenith), divided(horizon), divided(stops), divided(terms),
                    new LightingDefinition.Orbital(unit(lights[0]), divided(lights[1]), intensities[0] / total),
                    new LightingDefinition.Orbital(unit(lights[2]), divided(lights[3]), intensities[1] / total));
            }

            private float[] divided(float[] sum) {
                float[] mean = new float[sum.length];
                for (int index = 0; index < sum.length; index++) mean[index] = sum[index] / total;
                return mean;
            }

            private static float[] unit(float[] sum) {
                float length = (float) Math.sqrt(sum[0] * sum[0] + sum[1] * sum[1] + sum[2] * sum[2]);
                return length <= 0 ? sum : new float[] {sum[0] / length, sum[1] / length, sum[2] / length};
            }
        }
    }

    /**
     * Linear light as Java's frame shows it, sRGB channels from 0 to 1: exposed and mapped by
     * `generic`, as Bedrock's frame is, so a glow far brighter than the sky keeps its hue and fades
     * into it over a wide band.
     */
    public static float[] displayed(float[] light, float exposure) {
        float[] mapped = ToneMapper.GENERIC.map(new float[] {Math.max(light[0], 0) * exposure,
            Math.max(light[1], 0) * exposure, Math.max(light[2], 0) * exposure}, 1);
        return new float[] {encoded(mapped[0]), encoded(mapped[1]), encoded(mapped[2])};
    }

    /** The eight numbers of the model at one moment, in the order of {@link #DEFAULTS}. */
    private float[] scalars(int ticks) {
        Keyframes[] curves = {blendMin, blendStart, mieStart, blendMax, rayleighStrength, sunMieStrength,
            moonMieStrength, sunGlareShape};
        float[] values = new float[curves.length];
        for (int index = 0; index < curves.length; index++) {
            values[index] = curves[index] == null ? DEFAULTS[index] : curves[index].at(ticks).getFirst();
        }
        return values;
    }

    /**
     * The mie lobe toward one light: Henyey-Greenstein at an asymmetry of 0.9, over the cosine raised
     * to the glare shape. A shape of nothing gives every direction facing the light the whole lobe.
     */
    private static float lobe(float cosine, float shape) {
        float glare = Math.clamp((float) Math.pow(Math.max(cosine, 0), shape), 0f, 1f);
        float spread = 1.81f - glare * 1.8f;
        return glare * 0.0361f / (spread * (float) Math.sqrt(spread));
    }

    /** GLSL's smoothstep, which turns over when its edges are given the wrong way round. */
    static float smoothstep(float from, float to, float value) {
        if (from == to) return value < from ? 0 : 1;

        float place = Math.clamp((value - from) / (to - from), 0f, 1f);
        return place * place * (3 - 2 * place);
    }

    private static float cube(float value) {
        return value * value * value;
    }

    private static float[] linear(Keyframes colour, int ticks) {
        List<Float> channels = colour.at(ticks);
        return new float[] {decoded(channels.get(0) / 255f), decoded(channels.get(1) / 255f),
            decoded(channels.get(2) / 255f)};
    }

    static float luminance(float[] light) {
        return 0.2126f * light[0] + 0.7152f * light[1] + 0.0722f * light[2];
    }

    /** An sRGB channel from 0 to 1 as linear light. */
    public static float decoded(float channel) {
        return channel <= 0.04045f ? channel / 12.92f : (float) Math.pow((channel + 0.055f) / 1.055f, 2.4);
    }

    static float encoded(float linear) {
        return linear <= 0.0031308f ? linear * 12.92f : 1.055f * (float) Math.pow(linear, 1 / 2.4) - 0.055f;
    }
}
