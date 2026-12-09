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
 * One `lighting/` file, as much of it as the Vibrant Visuals parts read.
 *
 * Bedrock reads these files only under Vibrant Visuals, and its sun colour lights a surface beside
 * a sky ambient Java's one sky light already stands for, so nothing here reaches Java's own light
 * map, sky or day. The sun and the moon light the sky scattering, the End flash is laid over Java's
 * own flash, and the emissive desaturation goes into the glowing copy of a texture set. The
 * `ambient` and `sky` blocks are named against the pack.
 *
 * @param emissiveDesaturation how far toward grey a glowing pixel's light is, which the conversion
 *     writes into the glowing copy of a texture set
 */
public record LightingDefinition(String identifier, Keyframes orbitalOffset, Keyframes sunIlluminance,
    Keyframes sunColour, Keyframes moonIlluminance, Keyframes moonColour, float emissiveDesaturation) {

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

    /** The settings collection Bedrock gives every biome that names no other. */
    public static final String WHOLE_WORLD = "minecraft:default_lighting";

    /** What a light stating no colour is tinted with, which is no tint at all. */
    private static final List<Float> WHITE = List.of(255f, 255f, 255f);

    /** Every field a lighting file may carry, whether this converts it or names it. */
    private static final Set<String> KNOWN = Set.of("format_version", "description",
        "directional_lights", "emissive");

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

        return new LightingDefinition(identifier,
            orbital == null ? null : Keyframes.tryFrom(orbital.get("orbital_offset_degrees")),
            sun == null ? null : Keyframes.tryFrom(sun.get("illuminance")),
            sun == null ? null : Keyframes.tryFrom(sun.get("color")),
            moon == null ? null : Keyframes.tryFrom(moon.get("illuminance")),
            moon == null ? null : Keyframes.tryFrom(moon.get("color")),
            body.has("emissive") && body.get("emissive").isJsonObject()
                ? (float) Json.number(body.getAsJsonObject("emissive"), "desaturation", 0) : 0);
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
