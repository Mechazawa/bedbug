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
 * own flash, the emissive desaturation goes into the glowing copy of a texture set, and the
 * whole-world collection's `ambient` and `sky` blocks set the ambient light of a physically based
 * surface.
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

    /** The light the End's flashes throw: a strength in lux and a colour, each channel from 0 to 255. */
    public record Flash(float illuminance, float red, float green, float blue) {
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
    private static final float TWILIGHT = 0.1f;
    /** `sky_light_indirect_contribution_multiplier`, the share of the light the sky ambient takes. */
    private static final float SKY_SHARE = 0.25f;

    /** Every field a lighting file may carry, whether this converts it or names it. */
    private static final Set<String> KNOWN = Set.of("format_version", "description",
        "directional_lights", "emissive", "ambient", "sky");

    /** The blocks only the whole-world collection's are read of. */
    private static final List<String> WHOLE_WORLD_ONLY = List.of("ambient", "sky");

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
                    report(lighting.identifier(), root.getAsJsonObject("minecraft:lighting_settings"));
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

    /**
     * Names what the file states that nothing draws: a field no reader knows, and the ambient and sky
     * blocks of any collection but the whole-world one, which alone sets the ambient light.
     */
    private static void report(String identifier, JsonObject body) {
        body.keySet().stream().filter(name -> !KNOWN.contains(name))
            .forEach(name -> GapReport.current().unsupported("lighting " + name));
        if (identifier.equals(WHOLE_WORLD)) return;
        WHOLE_WORLD_ONLY.stream().filter(body::has)
            .forEach(name -> GapReport.current().unsupported("lighting " + name + ", read only from " + WHOLE_WORLD));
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
     * tilts that orbit toward the south. A file stating no sun illuminance lights the sky fully while
     * the sun stands more than a tenth above the horizon, fading to nothing a tenth below it.
     *
     * @param angle Java's `SUN_ANGLE`, in radians
     */
    public Orbital sun(int tick, float angle) {
        float[] direction = orbit(tick, angle);
        float intensity = sunIlluminance == null ? Math.clamp((direction[1] + 0.1f) / 0.2f, 0f, 1f)
            : sunIlluminance.at(tick).getFirst();
        return new Orbital(direction, bytes(sunColour, tick), intensity);
    }

    /** The moon at one moment, which gives no light where the file states none. */
    public Orbital moon(int tick, float angle) {
        return new Orbital(orbit(tick, angle), bytes(moonColour, tick),
            moonIlluminance == null ? 0 : moonIlluminance.at(tick).getFirst());
    }

    /**
     * The colour the directional light shines with, as the file's bytes over 255, which Bedrock does not
     * decode: the sun's while the sun is up and the moon's once it is below the horizon. A file stating
     * no moon colour keeps Mojang's, and one stating no sun colour gives nothing while the sun is up.
     *
     * @param sunAngle Java's `SUN_ANGLE`, in radians
     */
    public float[] hue(int tick, float sunAngle) {
        List<Float> bytes;
        if (Math.cos(sunAngle) >= 0) {
            if (sunColour == null) return new float[3];
            bytes = sunColour.at(tick);
        } else {
            bytes = moonColour == null ? VANILLA_MOON : moonColour.at(tick);
        }
        return new float[] {bytes.get(0) / 255f, bytes.get(1) / 255f, bytes.get(2) / 255f};
    }

    /**
     * Bedrock's directional light in Java's terms: {@link #hue} at the luminance {@link #brightness}
     * gives. Java's day light is near white where Bedrock's sun turns orange toward sunset, and Java has
     * no moon of its own, its night sky light being a violet with as much red as green where Bedrock's
     * moon is a paler blue.
     */
    public Vector3f directional(Vector3f skyLight, int tick, float sunAngle, float rainLevel) {
        float[] hue = hue(tick, sunAngle);
        float hueLuminance = luminance(hue[0], hue[1], hue[2]);
        float brightness = brightness(skyLight, tick, sunAngle, rainLevel);
        if (hueLuminance <= 0) return new Vector3f(skyLight).mul(brightness / Math.max(luminance(skyLight), 1e-6f));
        return new Vector3f(hue[0], hue[1], hue[2]).mul(brightness / hueLuminance);
    }

    /**
     * The luminance of Bedrock's directional light, Java's whole sky light at noon being the 100 lux
     * of Bedrock's noon sun. While the sun is up it is the sun's lux over 100, or Java's own sky light
     * where the file states no sun illuminance. Once the sun is {@link #TWILIGHT} below the horizon (the
     * sine of its depth) it is the moon's lux over 100, Mojang's 0.4 where the file states none; between
     * the two it goes in a straight line, so the light has no step at sunset. Rain takes a stated light
     * to nothing by the rain level, as Bedrock's directional light falls to 0 lux in rain (read from the
     * Bedrock client 1.26.65.1); thunder was not read and counts as the rain it falls in. Java's own
     * light, where the file states no sun, already dims in rain.
     */
    public float brightness(Vector3f skyLight, int tick, float sunAngle, float rainLevel) {
        float clear = 1 - Math.clamp(rainLevel, 0f, 1f);
        float day = sunIlluminance == null ? luminance(skyLight)
            : sunIlluminance.at(tick).getFirst() / SurfaceLight.SUN_LUX * clear;
        float depth = (float) -Math.cos(sunAngle);
        if (depth <= 0) return day;
        float night = Math.min(depth / TWILIGHT, 1);
        return day + (moonLux(tick, sunAngle) / SurfaceLight.SUN_LUX * clear - day) * night;
    }

    /**
     * Bedrock's sky ambient strength, `SkyAmbient.w`, in lux: 0.25 times the sky intensity times the
     * sun's, the moon's and the ambient illuminance the file states at the time, whatever the
     * directional light is and in rain alike (read from the Bedrock client 1.26.65.1). A file stating no
     * sun takes Java's whole sky light as the 100 lux sun.
     */
    public float skyStrength(Vector3f skyLight, int tick, float sunAngle) {
        float sunLux = sunIlluminance == null ? luminance(skyLight) * SurfaceLight.SUN_LUX
            : sunIlluminance.at(tick).getFirst();
        return SKY_SHARE * skyIntensity() * (sunLux + moonLux(tick, sunAngle) + ambient(tick).illuminance());
    }

    /** The moon's lux the file states, or Mojang's 0.4 while the sun is below the horizon. */
    private float moonLux(int tick, float sunAngle) {
        if (moonIlluminance != null) return moonIlluminance.at(tick).getFirst();
        return Math.cos(sunAngle) < 0 ? VANILLA_MOON_LUX : 0;
    }

    private static float luminance(Vector3f colour) {
        return luminance(colour.x, colour.y, colour.z);
    }

    private static float luminance(float red, float green, float blue) {
        return 0.2126f * red + 0.7152f * green + 0.0722f * blue;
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
