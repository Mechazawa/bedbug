package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One `lighting/` file, as much of it as the Vibrant Visuals parts read.
 *
 * Bedrock reads these files only under Vibrant Visuals, so nothing here reaches Java's own light
 * map, sky or day. The sun and the moon light the sky scattering, the End flash is laid over Java's
 * own flash, and the emissive desaturation goes into the glowing copy of a texture set. The sun,
 * the moon and the `ambient` and `sky` blocks of the collections the biomes around the camera name
 * light the surfaces, the air, the water and the clouds ({@link Moment}).
 *
 * @param emissiveDesaturation how far toward grey a glowing pixel's light is, which the conversion
 *     writes into the glowing copy of a texture set
 * @param skyIntensity the share of the sky's light in the ambient light, from 0.1 to 1
 */
public record LightingDefinition(String identifier, Keyframes orbitalOffset, Keyframes sunIlluminance,
    Keyframes sunColour, Keyframes moonIlluminance, Keyframes moonColour, float emissiveDesaturation,
    Keyframes ambientColour, Keyframes ambientIlluminance, float skyIntensity) {

    /**
     * The floor of the ambient light at one moment: a colour as the file's bytes over 255, which
     * Bedrock does not decode, and an illuminance in lux.
     */
    public record Ambient(float red, float green, float blue, float illuminance) {
        /** Mojang's own `minecraft:default_lighting`: white at 0.02 lux. */
        public static final Ambient VANILLA = new Ambient(1, 1, 1, 0.02f);
    }

    /** Mojang's own sky intensity, which a file stating no `sky` block keeps. */
    public static final float VANILLA_SKY_INTENSITY = 1;

    /**
     * The light the End's flashes throw: a strength in lux and a colour, each channel from 0 to 255.
     *
     * Read from the Bedrock client 1.26.65.1, a flash is the directional light, in the flash's colour as
     * its bytes over 255, from a direction above the horizon, its lux the waveform {@link #waveform}
     * times `min(1, height / sin 5 degrees)`. Mojang's own End flash states 3 lux and its light peaks at
     * 1 lux, so a flash's light is the waveform times its lux over {@link #MOJANG_LUX}.
     */
    public record Flash(float illuminance, float red, float green, float blue) {
        /** The lux of Mojang's own End flash, whose light peaks at 1 lux. */
        public static final float MOJANG_LUX = 3;
        /**
         * Java's own End flash, for a collection that states none: the lux its raise of the lightmap
         * stands for, in the End's sky light colour (#ac60cd).
         */
        public static final Flash JAVA = new Flash(MOJANG_LUX, 172, 96, 205);
        /** Where in a flash its light peaks, as a share of the flash. */
        public static final float PEAK = 0.1215f;
        /** The sine of 5 degrees, the height under which a flash's light fades to nothing. */
        private static final float FADE_HEIGHT = (float) Math.sin(Math.toRadians(5));
        /** The light after the peak, at {@link #FALL_AT} through the flash, read off the Bedrock client. */
        private static final float[] FALL = {1, 0.98f, 0.91f, 0.79f, 0.61f, 0.54f, 0.41f, 0.32f, 0.248f};
        private static final float[] FALL_AT = {PEAK, 0.14f, 0.16f, 0.18f, 0.20f, 0.22f, 0.30f, 0.40f, 0.50f};

        /**
         * How bright a flash of Mojang's is, from 0 to 1, at `progress` through it, read from the Bedrock
         * client 1.26.65.1: `1 - (1 - p / 0.1215)^2` up to the peak, the median of Bedrock's flashes
         * after it, in straight lines between the readings, and `0.4 (1 - p) + 0.2 (1 - p)^2` from
         * halfway on. Nothing outside the flash.
         */
        public static float waveform(float progress) {
            if (progress <= 0 || progress >= 1) return 0;
            if (progress <= PEAK) {
                float left = 1 - progress / PEAK;
                return 1 - left * left;
            }
            if (progress >= FALL_AT[FALL_AT.length - 1]) {
                float left = 1 - progress;
                return 0.4f * left + 0.2f * left * left;
            }
            int above = 1;
            while (FALL_AT[above] < progress) above++;
            float share = (progress - FALL_AT[above - 1]) / (FALL_AT[above] - FALL_AT[above - 1]);
            return FALL[above - 1] + (FALL[above] - FALL[above - 1]) * share;
        }

        /**
         * The light this flash throws at `progress` through it from `direction`, of length one.
         *
         * @param progress how far through the flash, from 0 to 1, anything else outside it
         */
        public Orbital light(float progress, float[] direction) {
            float fade = Math.clamp(direction[1] / FADE_HEIGHT, 0f, 1f);
            return new Orbital(direction, new float[] {red / 255, green / 255, blue / 255},
                fade * waveform(progress) * illuminance / MOJANG_LUX);
        }

        static Flash tryFrom(JsonObject lights) {
            JsonObject body = lights == null ? null : lights.getAsJsonObject("flash");
            if (body == null) return null;

            Keyframes illuminance = Keyframes.tryFrom(body.get("illuminance"));
            List<Float> colour = Keyframes.tryFrom(body.get("color")) == null ? WHITE
                : Keyframes.tryFrom(body.get("color")).at(0);
            return new Flash(illuminance == null ? 0 : illuminance.at(0).getFirst(), colour.get(0),
                colour.get(1), colour.get(2));
        }
    }

    /**
     * One orbital light as the sky scatters it.
     *
     * @param direction where the light stands, of length one
     * @param colour its colour as the file's bytes over 255, which Bedrock scatters without decoding
     * @param intensity its illuminance in the lux the file states
     */
    public record Orbital(float[] direction, float[] colour, float intensity) {
        /** The cosine between the light and a direction of length one. */
        public float towards(float[] view) {
            return direction[0] * view[0] + direction[1] * view[1] + direction[2] * view[2];
        }
    }

    /** The settings collection Bedrock gives every biome that names no other. */
    public static final String WHOLE_WORLD = "minecraft:default_lighting";

    /** What a light stating no colour is tinted with, which is no tint at all. */
    private static final List<Float> WHITE = List.of(255f, 255f, 255f);
    /** The moon's colour in Mojang's `minecraft:default_lighting`, which Bedrock keeps where no file states one. */
    private static final List<Float> VANILLA_MOON = List.of(163f, 182f, 255f);
    /** The moon's illuminance in Mojang's `minecraft:default_lighting` through the night. */
    private static final float VANILLA_MOON_LUX = 0.4f;
    /** The height of a light 85 degrees from the zenith, under which the directional light fades out. */
    private static final float SETTING = (float) Math.cos(Math.toRadians(85));
    /** How far below the horizon, as the height of its direction, a light's sky lux fades to nothing. */
    private static final float SKY_FADE_DEPTH = 0.5f;
    /** `sky_light_indirect_contribution_multiplier`, the share of the light the sky ambient takes. */
    private static final float SKY_SHARE = 0.25f;

    /** Every field a lighting file may carry, whether this converts it or names it. */
    private static final Set<String> KNOWN = Set.of("format_version", "description",
        "directional_lights", "emissive", "ambient", "sky");

    /** Every lighting settings collection the resource pack ships, by identifier. */
    public static Map<String, LightingDefinition> readAll(BedrockPack pack) {
        return pack.parsed(LightingDefinition.class.getName(), () -> {
            Map<String, LightingDefinition> found = new LinkedHashMap<>();

            for (Path file : pack.list("lighting", ".json")) {
                try {
                    JsonObject root = Json.parseObject(file);
                    if (!pack.mojangsOwn() && copiesMojang(root)) continue;
                    LightingDefinition lighting = tryFrom(root);
                    if (lighting == null) continue;
                    report(root.getAsJsonObject("minecraft:lighting_settings"));
                    found.put(lighting.identifier(), lighting);
                } catch (IOException | RuntimeException error) {
                    McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
                }
            }
            return Collections.unmodifiableMap(found);
        });
    }

    /**
     * The End flash of every collection the resource pack ships that states one, by identifier,
     * read without reporting anything: the conversion already named what the files drop.
     */
    public static Map<String, Flash> flashes(BedrockPack pack) {
        Map<String, Flash> found = new LinkedHashMap<>();
        for (Path file : pack.list("lighting", ".json")) {
            try {
                JsonObject body = Json.parseObject(file).getAsJsonObject("minecraft:lighting_settings");
                JsonObject description = body == null ? null : body.getAsJsonObject("description");
                String identifier = description == null ? null : Json.text(description, "identifier", null);
                if (identifier == null) continue;
                if (!pack.mojangsOwn() && MojangCopy.LIGHTING.matches(identifier, body)) continue;
                Flash flash = Flash.tryFrom(body.getAsJsonObject("directional_lights"));
                if (flash != null) found.put(identifier, flash);
            } catch (IOException | RuntimeException error) {
                McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
            }
        }
        return found;
    }

    /**
     * Whether the file is one of Mojang's own copied unchanged, which leaves the game's own
     * lighting as it is.
     */
    private static boolean copiesMojang(JsonObject root) {
        JsonObject body = root.getAsJsonObject("minecraft:lighting_settings");
        JsonObject description = body == null ? null : body.getAsJsonObject("description");
        String identifier = description == null ? null : Json.text(description, "identifier", null);
        return identifier != null && MojangCopy.LIGHTING.leftToJava(identifier, body);
    }

    /** Names what the file states that nothing draws: a field no reader knows. */
    private static void report(JsonObject body) {
        body.keySet().stream().filter(name -> !KNOWN.contains(name))
            .forEach(name -> GapReport.current().unsupported("lighting " + name));
    }

    /** One file, or nothing where it carries no lighting settings collection. */
    public static LightingDefinition tryFrom(JsonObject root) {
        JsonObject body = root.getAsJsonObject("minecraft:lighting_settings");
        if (body == null) return null;

        JsonObject description = body.getAsJsonObject("description");
        String identifier = description == null ? null : Json.text(description, "identifier", null);
        if (identifier == null) return null;

        JsonObject orbital = orbital(body.getAsJsonObject("directional_lights"));
        JsonObject sun = orbital == null ? null : orbital.getAsJsonObject("sun");
        JsonObject moon = orbital == null ? null : orbital.getAsJsonObject("moon");
        JsonObject ambient = body.has("ambient") && body.get("ambient").isJsonObject()
            ? body.getAsJsonObject("ambient") : null;
        JsonObject sky = body.has("sky") && body.get("sky").isJsonObject() ? body.getAsJsonObject("sky") : null;

        return new LightingDefinition(identifier,
            orbital == null ? null : Keyframes.tryFrom(orbital.get("orbital_offset_degrees")),
            sun == null ? null : Keyframes.tryFrom(sun.get("illuminance")),
            sun == null ? null : Keyframes.tryFrom(sun.get("color")),
            moon == null ? null : Keyframes.tryFrom(moon.get("illuminance")),
            moon == null ? null : Keyframes.tryFrom(moon.get("color")),
            body.has("emissive") && body.get("emissive").isJsonObject()
                ? (float) Json.number(body.getAsJsonObject("emissive"), "desaturation", 0) : 0,
            ambient == null ? null : Keyframes.tryFrom(ambient.get("color")),
            ambient == null ? null : Keyframes.tryFrom(ambient.get("illuminance")),
            sky == null ? VANILLA_SKY_INTENSITY
                : Math.clamp((float) Json.number(sky, "intensity", VANILLA_SKY_INTENSITY), 0.1f, 1f));
    }

    /**
     * The ambient light's floor at one moment. A file stating no `ambient` block keeps Mojang's, and
     * one stating only a colour or only an illuminance keeps Mojang's for the other.
     */
    public Ambient ambient(int tick) {
        List<Float> colour = ambientColour == null ? WHITE : ambientColour.at(tick);
        float illuminance = ambientIlluminance == null ? Ambient.VANILLA.illuminance()
            : Math.clamp(ambientIlluminance.at(tick).getFirst(), 0f, 5f);
        return new Ambient(colour.get(0) / 255f, colour.get(1) / 255f, colour.get(2) / 255f, illuminance);
    }

    /**
     * The sun at one moment, standing where Java draws it.
     *
     * Java turns its sun about the north-south axis, overhead at noon; `orbital_offset_degrees`
     * tilts that orbit toward the south. A stated illuminance fades below the horizon
     * ({@link #skyFade}). A file stating no sun illuminance lights the sky fully while the sun stands
     * more than a tenth above the horizon, fading to nothing a tenth below it.
     *
     * @param angle Java's `SUN_ANGLE`, in radians
     */
    public Orbital sun(int tick, float angle) {
        float[] direction = orbit(tick, angle);
        float intensity = sunIlluminance == null ? Math.clamp((direction[1] + 0.1f) / 0.2f, 0f, 1f)
            : sunIlluminance.at(tick).getFirst() * skyFade(direction[1]);
        return new Orbital(direction, bytes(sunColour, tick), intensity);
    }

    /** The moon at one moment, which gives no light where the file states none. */
    public Orbital moon(int tick, float angle) {
        float[] direction = orbit(tick, angle);
        return new Orbital(direction, bytes(moonColour, tick),
            moonIlluminance == null ? 0 : moonIlluminance.at(tick).getFirst() * skyFade(direction[1]));
    }

    /**
     * The share of its lux a light gives the sky term and the sky ambient (`SunColor.w`, `MoonColor.w`):
     * all of it while it is above the horizon, fading to nothing as the height of its direction falls to
     * -0.5 (read from the Bedrock client 1.26.65.1).
     */
    static float skyFade(float height) {
        return height >= 0 ? 1 : Math.clamp((height + SKY_FADE_DEPTH) / SKY_FADE_DEPTH, 0f, 1f);
    }

    /**
     * The share of its lux the directional light keeps: all of it while the light stands 85 degrees or
     * less from the zenith, fading to nothing at the horizon (read from the Bedrock client 1.26.65.1).
     */
    static float directionalFade(float height) {
        return height >= SETTING ? 1 : Math.clamp(height / SETTING, 0f, 1f);
    }

    /**
     * The lighting of one moment, as the Vibrant Visuals parts light a surface, the air, the water and
     * the clouds with it. Java's day light is near white where Bedrock's sun turns orange toward sunset,
     * and Java has no moon of its own, its night sky light being a violet with as much red as green
     * where Bedrock's moon is a paler blue, so the directional light is the file's colour times its lux,
     * as Bedrock uploads it (read from the Bedrock client 1.26.65.1): an orange sun of 36 lux lights
     * with less than 36 lux of luminance.
     *
     * @param hue the directional light's colour as the file's bytes over 255, which Bedrock does not
     *     decode: the sun's while the sun is up, the moon's once it is below the horizon, Mojang's moon
     *     colour for a file stating none, and Java's sky light at a luminance of one where the file
     *     states no sun colour
     * @param brightness the directional light's lux over 100, Java's whole sky light at noon being the
     *     100 lux of Bedrock's noon sun
     * @param skyStrength Bedrock's sky ambient strength, `SkyAmbient.w`, in lux
     * @param floor the ambient light's floor
     */
    public record Moment(Vector3f hue, float brightness, float skyStrength, Ambient floor) {
        /** Bedrock's directional light in Java's terms: {@link #hue} times {@link #brightness}. */
        public Vector3f directional() {
            return new Vector3f(hue).mul(brightness);
        }

        /**
         * The moments of the biomes around the camera, weighed: every number by its weight, the hue and
         * the floor's colour channel by channel, as the sky's settings are blended.
         */
        public static final class Blend {
            private final Vector3f hue = new Vector3f();
            private final Vector3f floorColour = new Vector3f();
            private float brightness;
            private float skyStrength;
            private float floorLux;
            private float total;

            public void add(Moment moment, float weight) {
                total += weight;
                hue.add(new Vector3f(moment.hue).mul(weight));
                floorColour.add(new Vector3f(moment.floor.red(), moment.floor.green(), moment.floor.blue())
                    .mul(weight));
                brightness += moment.brightness * weight;
                skyStrength += moment.skyStrength * weight;
                floorLux += moment.floor.illuminance() * weight;
            }

            /** The blend, or nothing where no moment was added. */
            public Moment result() {
                if (total <= 0) return null;
                Vector3f colour = new Vector3f(floorColour).div(total);
                return new Moment(new Vector3f(hue).div(total), brightness / total, skyStrength / total,
                    new Ambient(colour.x, colour.y, colour.z, floorLux / total));
            }
        }
    }

    /**
     * This collection's lighting at one moment.
     *
     * The directional light is the sun from the moment it rises to the moment it sets, and the moon the
     * rest of the time, each faded over its last 5 degrees above the horizon ({@link #directionalFade}),
     * so the light goes to nothing at sunset and comes back as the moon rises (read from the Bedrock
     * client 1.26.65.1). Its luminance is the sun's lux over 100, or Java's own sky light where the file
     * states no sun illuminance, and the moon's lux over 100, Mojang's 0.4 where the file states none.
     * Weather takes a stated light to `AtmosphericWeather.directionalShare(k)` of its lux and its hue
     * toward `rain_sky_color`'s grey by `k`, the weather weight (`WeatherWeights`), read from the
     * Bedrock client 1.26.65.1. Java's own light, where the file states no sun, already dims in rain.
     *
     * The sky ambient's strength is 0.25 times the sky intensity times the sun's and the moon's lux,
     * each faded below the horizon by its own height ({@link #skyFade}), and the ambient illuminance,
     * whatever the directional light is and in rain alike (read from the Bedrock client 1.26.65.1). A
     * file stating no sun takes Java's whole sky light as the 100 lux sun.
     *
     * @param skyLight Java's sky light colour and factor now, linear
     * @param sunAngle Java's `SUN_ANGLE`, in radians
     * @param weather the weather weight, from 0 in clear weather to 1
     */
    public Moment at(Vector3f skyLight, int tick, float sunAngle, float weather) {
        float share = Math.clamp(weather, 0f, 1f);
        float clear = AtmosphericWeather.directionalShare(share);
        float sunHeight = orbit(tick, sunAngle)[1];
        float moonHeight = -sunHeight;
        float sunLux = sunIlluminance == null ? luminance(skyLight) * SurfaceLight.SUN_LUX
            : sunIlluminance.at(tick).getFirst();
        float moonLux = moonIlluminance == null ? VANILLA_MOON_LUX : moonIlluminance.at(tick).getFirst();
        boolean sunUp = Math.cos(sunAngle) >= 0;

        float brightness;
        Vector3f hue;
        if (sunUp) {
            float lux = sunIlluminance == null ? sunLux : sunLux * clear;
            brightness = lux / SurfaceLight.SUN_LUX * directionalFade(sunHeight);
            hue = sunColour == null ? new Vector3f(skyLight).div(Math.max(luminance(skyLight), 1e-6f))
                : rgb(sunColour.at(tick));
        } else {
            brightness = moonLux * clear / SurfaceLight.SUN_LUX * directionalFade(moonHeight);
            hue = rgb(moonColour == null ? VANILLA_MOON : moonColour.at(tick));
        }
        float grey = AtmosphericWeather.RAIN_SKY / 255f;
        hue.lerp(new Vector3f(grey), share);
        Ambient floor = ambient(tick);
        float skyStrength = SKY_SHARE * skyIntensity()
            * (sunLux * skyFade(sunHeight) + moonLux * skyFade(moonHeight) + floor.illuminance());
        return new Moment(hue, brightness, skyStrength, floor);
    }

    private static Vector3f rgb(List<Float> bytes) {
        return new Vector3f(bytes.get(0) / 255f, bytes.get(1) / 255f, bytes.get(2) / 255f);
    }

    private static float luminance(Vector3f colour) {
        return 0.2126f * colour.x + 0.7152f * colour.y + 0.0722f * colour.z;
    }

    private float[] orbit(int tick, float angle) {
        double tilt = orbitalOffset == null ? 0 : Math.toRadians(orbitalOffset.at(tick).getFirst());
        double height = Math.cos(angle);
        return new float[] {(float) -Math.sin(angle), (float) (height * Math.cos(tilt)),
            (float) (height * Math.sin(tilt))};
    }

    private static float[] bytes(Keyframes colour, int tick) {
        List<Float> channels = colour == null ? WHITE : colour.at(tick);
        return new float[] {channels.get(0) / 255f, channels.get(1) / 255f, channels.get(2) / 255f};
    }

    /**
     * The block holding the sun and the moon, which a pack writes in either of two places.
     *
     * A file written for 1.21.80 or newer puts them under `orbital` beside the End flash, and
     * one written before that puts them straight under `directional_lights`.
     */
    private static JsonObject orbital(JsonObject lights) {
        if (lights == null) return null;

        JsonObject nested = lights.getAsJsonObject("orbital");
        return nested == null ? lights : nested;
    }
}
