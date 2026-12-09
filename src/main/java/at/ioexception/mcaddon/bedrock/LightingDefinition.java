package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One `lighting/` file, as much of it as Java's environment attributes carry.
 *
 * Bedrock lights a scene with two orbital lights and an ambient term, each stated in lux across the
 * day. Java has no lux anywhere: `EnvironmentAttributes` carries one sky light colour, one sky light
 * level and one ambient light colour, all of them fractions and colours. So the sun and the moon are
 * folded into that one sky light, each measured against the brightest the file itself makes it, and
 * the moon's share is scaled to the fraction Java's own night runs at.
 *
 * The ambient term is a colour weighed by its lux, measured against Mojang's own default (white at
 * 0.02 lux) standing for Java's own overworld floor, {@link #JAVA_AMBIENT}. Bedrock's auto exposure
 * lifts that floor out of the dark and Java's frame has none, so the physical scale (a lightmap unit
 * being about 125 lux) would draw a cave black where Java draws it dim.
 *
 * `directional_lights.flash` is the light the End's flashes throw, which the client reads on its own
 * through {@link #flashes} and lays over Java's own flash.
 *
 * @param emissiveDesaturation how far toward grey a glowing pixel's light is, which the conversion
 *     writes into the glowing copy of a texture set
 */
public record LightingDefinition(String identifier, Keyframes ambientColour, Keyframes skyIntensity,
    Keyframes orbitalOffset, Keyframes sunIlluminance, Keyframes sunColour,
    Keyframes moonIlluminance, Keyframes moonColour, float emissiveDesaturation) {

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
     * @param colour its colour in linear light
     * @param intensity its illuminance in the lux the file states
     */
    public record Orbital(float[] direction, float[] colour, float intensity) {
        /** The cosine between the light and a direction of length one. */
        public float towards(float[] view) {
            return direction[0] * view[0] + direction[1] * view[1] + direction[2] * view[2];
        }
    }

    /**
     * The fraction of full sky light Java's own night runs at.
     *
     * Bedrock's moon is stated in lux beside a sun hundreds of times stronger, and a sky light level
     * is a fraction of fifteen. Taking the moon's own curve as a fraction of itself and scaling it
     * here is what makes a file carrying Bedrock's own default curves come out at the level Java
     * already uses after dark.
     */
    public static final float NIGHT_SKY_LIGHT = 4f / 15f;

    /** The settings collection Bedrock gives every biome that names no other. */
    public static final String WHOLE_WORLD = "minecraft:default_lighting";

    /** Java's own overworld ambient light, `#0a0a0a`, as a share of full light. */
    private static final float JAVA_AMBIENT = 10f / 255f;

    /** The ambient illuminance Mojang's own lighting states, and a file stating none takes. */
    private static final float DEFAULT_AMBIENT_LUX = 0.02f;

    /** What an unlit sky light is tinted with, which is no tint at all. */
    private static final List<Float> WHITE = List.of(255f, 255f, 255f);

    /** Every field a lighting file may carry, whether this converts it or names it. */
    private static final Set<String> KNOWN = Set.of("format_version", "description", "ambient",
        "directional_lights", "emissive", "sky");

    /** Every lighting settings collection the resource pack ships, by identifier. */
    public static Map<String, LightingDefinition> readAll(BedrockPack pack) {
        return pack.parsed(LightingDefinition.class.getName(), () -> {
            Map<String, LightingDefinition> found = new LinkedHashMap<>();

            for (Path file : pack.list("lighting", ".json")) {
                try {
                    JsonObject root = Json.parseObject(file);
                    if (copiesMojang(root)) continue;
                    LightingDefinition lighting = tryFrom(root);
                    if (lighting == null) continue;
                    report(root.getAsJsonObject("minecraft:lighting_settings"));
                    if (!lighting.wholeWorld() && lighting.carriesMoreThanAFlash()) {
                        GapReport.current().unsupported(
                            "lighting one biome names, which Java gives a dimension");
                    }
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
                if (identifier == null || MojangCopy.LIGHTING.matches(identifier, body)) continue;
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

    /** Names what the file states that nothing draws. */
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
        JsonObject sky = body.getAsJsonObject("sky");

        return new LightingDefinition(identifier,
            ambient(body.getAsJsonObject("ambient")),
            sky == null ? null : Keyframes.tryFrom(sky.get("intensity")),
            orbital == null ? null : Keyframes.tryFrom(orbital.get("orbital_offset_degrees")),
            sun == null ? null : Keyframes.tryFrom(sun.get("illuminance")),
            sun == null ? null : Keyframes.tryFrom(sun.get("color")),
            moon == null ? null : Keyframes.tryFrom(moon.get("illuminance")),
            moon == null ? null : Keyframes.tryFrom(moon.get("color")),
            body.has("emissive") && body.get("emissive").isJsonObject()
                ? (float) Json.number(body.getAsJsonObject("emissive"), "desaturation", 0) : 0);
    }

    /**
     * The ambient colour weighed by its lux, capped at the colour as written so its hue stays.
     *
     * A colour stated without a lux takes Mojang's default 0.02, and a lux without a colour is white,
     * which every Mojang file states.
     */
    private static Keyframes ambient(JsonObject ambient) {
        if (ambient == null) return null;
        Keyframes colour = Keyframes.tryFrom(ambient.get("color"));
        Keyframes lux = Keyframes.tryFrom(ambient.get("illuminance"));
        if (colour == null && lux == null) return null;

        Keyframes stated = colour == null ? new Keyframes(List.of(new Keyframes.Stop(0, WHITE))) : colour;
        List<Integer> ticks = new ArrayList<>(stated.times());
        if (lux != null) ticks.addAll(lux.times());
        return Keyframes.sampled(ticks, tick -> {
            float illuminance = lux == null ? DEFAULT_AMBIENT_LUX : lux.at(tick).getFirst();
            float weight = Math.clamp(illuminance / DEFAULT_AMBIENT_LUX * JAVA_AMBIENT, 0f, 1f);
            return stated.at(tick).stream().map(channel -> channel * weight).toList();
        });
    }

    /** Whether anything here but the End flash, which the client reads for any biome, was stated. */
    private boolean carriesMoreThanAFlash() {
        return ambientColour != null || skyIntensity != null || orbitalOffset != null
            || sunIlluminance != null || sunColour != null || moonIlluminance != null || moonColour != null
            || emissiveDesaturation != 0;
    }

    /**
     * Whether these settings light the whole world rather than one biome.
     *
     * Bedrock hands a biome the collection its `minecraft:lighting_identifier` names and this one to
     * every biome that names nothing, which is what makes this the only one with a world to reach:
     * Java hangs a timeline off a `DimensionType` and a biome carries constants alone.
     */
    public boolean wholeWorld() {
        return WHOLE_WORLD.equals(identifier);
    }

    /**
     * How much of Java's sky light the two orbital lights leave lit, across the day.
     *
     * Each light is measured against the brightest the file itself makes it, so a file carrying the
     * sun at a hundred lux and the moon at four tenths comes out full by day rather than four
     * hundred times too bright, and the two are combined by whichever is lighting the sky at that
     * moment.
     */
    public Keyframes skyLightLevel() {
        if (sunIlluminance == null && moonIlluminance == null) return null;

        float sunPeak = sunIlluminance == null ? 0 : sunIlluminance.peak();
        float moonPeak = moonIlluminance == null ? 0 : moonIlluminance.peak();
        return Keyframes.sampled(momentsOf(sunIlluminance, moonIlluminance),
            tick -> List.of(Math.max(fraction(sunIlluminance, sunPeak, tick),
                fraction(moonIlluminance, moonPeak, tick) * NIGHT_SKY_LIGHT)));
    }

    /**
     * What Java's one sky light is tinted with, across the day.
     *
     * The tint is the two lights' own colours mixed by how much each of them is lighting the sky, so
     * the sun's colour holds while the sun is up, the moon's takes over after dark and the two blend
     * through dusk. A moment with neither light on has no colour to mix and is left untinted.
     */
    public Keyframes skyLightColour() {
        if (sunColour == null && moonColour == null) return null;

        float sunPeak = sunIlluminance == null ? 0 : sunIlluminance.peak();
        float moonPeak = moonIlluminance == null ? 0 : moonIlluminance.peak();
        return Keyframes.sampled(
            momentsOf(sunIlluminance, moonIlluminance, sunColour, moonColour),
            tick -> mixed(fraction(sunIlluminance, sunPeak, tick),
                fraction(moonIlluminance, moonPeak, tick), tick));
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
        return new Orbital(direction, linear(sunColour, tick), intensity);
    }

    /** The moon at one moment, which gives no light where the file states none. */
    public Orbital moon(int tick, float angle) {
        return new Orbital(orbit(tick, angle), linear(moonColour, tick),
            moonIlluminance == null ? 0 : moonIlluminance.at(tick).getFirst());
    }

    private float[] orbit(int tick, float angle) {
        double tilt = orbitalOffset == null ? 0 : Math.toRadians(orbitalOffset.at(tick).getFirst());
        double height = Math.cos(angle);
        return new float[] {(float) -Math.sin(angle), (float) (height * Math.cos(tilt)),
            (float) (height * Math.sin(tilt))};
    }

    private static float[] linear(Keyframes colour, int tick) {
        List<Float> channels = colour == null ? WHITE : colour.at(tick);
        return new float[] {AtmosphereDefinition.decoded(channels.get(0) / 255f),
            AtmosphereDefinition.decoded(channels.get(1) / 255f),
            AtmosphereDefinition.decoded(channels.get(2) / 255f)};
    }

    private List<Float> mixed(float sunShare, float moonShare, int tick) {
        List<Float> sun = sunColour == null ? WHITE : sunColour.at(tick);
        List<Float> moon = moonColour == null ? WHITE : moonColour.at(tick);
        float total = sunShare + moonShare;
        if (total <= 0) return WHITE;

        List<Float> mixed = new ArrayList<>(sun.size());
        for (int channel = 0; channel < sun.size(); channel++) {
            mixed.add((sun.get(channel) * sunShare + moon.get(channel) * moonShare) / total);
        }
        return List.copyOf(mixed);
    }

    /**
     * How much of its own brightest a light is at one moment.
     *
     * A light a file never turns on has no brightest to measure against and gives nothing, which is
     * what keeps a lighting file stating only a sun from dividing by nothing for the moon.
     */
    private static float fraction(Keyframes illuminance, float peak, int tick) {
        if (illuminance == null || peak <= 0) return 0;

        return Math.clamp(illuminance.at(tick).getFirst() / peak, 0f, 1f);
    }

    /** Every tick any of these curves states something at, which is where a fold is worked out. */
    private static List<Integer> momentsOf(Keyframes... curves) {
        List<Integer> moments = new ArrayList<>();
        for (Keyframes curve : curves) {
            if (curve != null) moments.addAll(curve.times());
        }
        return moments;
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
