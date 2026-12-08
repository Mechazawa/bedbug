package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;

import java.io.IOException;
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
 * the whole scattering model instead ({@link #scatter}), which is the Vibrant Visuals sky scattering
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

    /** The linear luminance the sky's average is shown at, where Bedrock's own noon sky stands. */
    private static final float SHOWN_AVERAGE = 0.32f;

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
     * The light Bedrock's sky scatters toward the eye from one direction, in Bedrock's own units.
     *
     * @param ticks the moment of Java's day the curves are read at
     * @param view the direction looked in, of length one
     */
    public Scattered scatter(int ticks, float[] view, LightingDefinition.Orbital sun,
        LightingDefinition.Orbital moon) {
        float[] values = scalars(ticks);
        float min = values[0];
        float start = values[1];
        float mieStart = values[2];
        float max = values[3];
        float[] zenith = linear(zenithColour != null ? zenithColour : horizonColour, ticks);
        float[] horizon = linear(horizonColour != null ? horizonColour : zenithColour, ticks);

        float rayleighHeight = cube(1 - smoothstep(min - max, start, view[1]));
        float mieHeight = cube(1 - smoothstep(min - max, mieStart - max, view[1]));
        float sunCosine = sun.towards(view);
        float moonCosine = moon.towards(view);
        float phase = sun.intensity() * 0.75f * (1 + sunCosine * sunCosine)
            + moon.intensity() * 0.75f * (1 + moonCosine * moonCosine);
        float rayleighScale = values[4] * INVERSE_FOUR_PI * phase;
        float sunLobe = lobe(sunCosine, values[7]) * sun.intensity() * values[5];
        float moonLobe = lobe(moonCosine, values[7]) * moon.intensity() * values[6];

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
     * What one unit of Bedrock's scattered light is worth on Java's screen at one moment.
     *
     * Bedrock exposes its frame by the frame's average luminance, averaged in log space, which Java's
     * frame has no pass for. The sky's own log average across {@link #AVERAGED} stands for it, shown at
     * {@link #SHOWN_AVERAGE} and taken as no less than {@link #LEAST_AVERAGE}.
     */
    public float exposure(int ticks, LightingDefinition.Orbital sun, LightingDefinition.Orbital moon) {
        double logs = 0;
        for (float[] view : AVERAGED) {
            logs += Math.log(Math.max(luminance(scatter(ticks, view, sun, moon).total()), Float.MIN_NORMAL));
        }
        return SHOWN_AVERAGE / Math.max((float) Math.exp(logs / AVERAGED.length), LEAST_AVERAGE);
    }

    /**
     * Linear light, exposed and written as sRGB channels from 0 to 1. A colour brighter than the
     * screen shows is scaled down whole, so it keeps its hue.
     */
    public static float[] displayed(float[] light, float exposure) {
        float brightest = Math.max(light[0], Math.max(light[1], light[2])) * exposure;
        float scale = brightest > 1 ? exposure / brightest : exposure;
        float[] shown = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            shown[channel] = encoded(Math.max(light[channel] * scale, 0f));
        }
        return shown;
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
