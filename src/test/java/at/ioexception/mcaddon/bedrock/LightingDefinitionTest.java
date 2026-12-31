package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.util.Json;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How a Bedrock lighting or atmospherics file is read: its curves against Java's day, and what of it
 * is named against the pack.
 */
class LightingDefinitionTest {

    @org.junit.jupiter.api.BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    /** A lighting file carrying every field, with a sun and a moon a day apart in strength. */
    private static final String LIGHTING = """
        {
          "format_version": "1.21.80",
          "minecraft:lighting_settings": {
            "description": {"identifier": "minecraft:default_lighting"},
            "directional_lights": {
              "orbital": {
                "sun": {
                  "illuminance": {"0.00": 80.0, "0.25": 0.0, "0.50": 0.0, "0.75": 0.0},
                  "color": {"0.00": [255, 244, 214], "0.50": [255, 168, 96]}
                },
                "moon": {
                  "illuminance": {"0.00": 0.0, "0.25": 0.0, "0.50": 0.5, "0.75": 0.0},
                  "color": "#8fa8ff"
                },
                "orbital_offset_degrees": 12.0
              },
              "flash": {"illuminance": 8.0, "color": [228, 93, 255]}
            },
            "emissive": {"desaturation": 0.15},
            "ambient": {"color": "#2b3042", "illuminance": 0.03},
            "sky": {"intensity": 0.8}
          }
        }
        """;

    /** The same lights written the way a pack made before the `orbital` block put them. */
    private static final String FLAT_LIGHTING = """
        {
          "format_version": "1.21.70",
          "minecraft:lighting_settings": {
            "description": {"identifier": "tp:glade_lighting"},
            "directional_lights": {
              "sun": {"illuminance": 60.0, "color": [255, 238, 196]},
              "moon": {"illuminance": 0.35, "color": [150, 176, 255]}
            }
          }
        }
        """;

    private static final String ATMOSPHERE = """
        {
          "format_version": "1.21.40",
          "minecraft:atmosphere_settings": {
            "description": {"identifier": "minecraft:default_atmospherics"},
            "sky_zenith_color": {"0.00": [84, 134, 198], "0.50": [10, 12, 28]},
            "sky_horizon_color": {"0.25": "#f0a05a", "0.75": "#f0a05a"},
            "rayleigh_strength": 8.0,
            "sun_glare_shape": 0.05
          }
        }
        """;

    /**
     * Bedrock's day starts at noon and Java's at sunrise, so a time reaches Java a quarter later.
     *
     * These four are the corners the rest of a curve hangs off: getting the offset wrong moves every
     * sunset in a pack to midnight and nothing about the file would look wrong.
     */
    @Test
    void aTimeOfDayBecomesTheTickJavaCountsIt() {
        assertEquals(6000, Keyframes.tickOf(0f));
        assertEquals(12000, Keyframes.tickOf(0.25f));
        assertEquals(18000, Keyframes.tickOf(0.5f));
        assertEquals(0, Keyframes.tickOf(0.75f));
        assertEquals(6000, Keyframes.tickOf(1f));
    }

    /** Bedrock writes a colour as components or as hex, and both are the same three channels. */
    @Test
    void aColourIsReadInBothShapes() {
        assertEquals(List.of(255f, 168f, 96f),
            Keyframes.tryFrom(Json.parse("[255, 168, 96]")).at(0));
        assertEquals(List.of(255f, 168f, 96f),
            Keyframes.tryFrom(Json.parse("\"#ffa860\"")).at(0));
    }

    /** A bare value is a curve that never moves, and stands at every tick of the day. */
    @Test
    void aBareValueStandsAllDay() {
        Keyframes flat = Keyframes.tryFrom(Json.parse("0.8"));

        assertEquals(1, flat.stops().size());
        assertEquals(List.of(0.8f), flat.at(0));
        assertEquals(List.of(0.8f), flat.at(17000));
    }

    /**
     * Between two stops a curve is straight, and the last stop runs into the first across midnight. It
     * is read at the sun's turn since noon, the clock's fraction eased by a third toward a cosine: at
     * tick 12000 the sun has turned 0.21548 of the way round, at 0 it has turned 0.78452 and at 21000
     * 0.64711.
     */
    @Test
    void aCurveIsStraightBetweenItsStopsReadAtTheSunsTurn() {
        Keyframes curve = Keyframes.tryFrom(Json.parse("{\"0.0\": 0.0, \"0.5\": 12.0}"));

        assertEquals(12f, curve.at(18000).getFirst(), 1e-4);
        assertEquals(5.17157f, curve.at(12000).getFirst(), 1e-3);
        assertEquals(5.17157f, curve.at(0).getFirst(), 1e-3);
        assertEquals(8.46927f, curve.at(21000).getFirst(), 1e-3);
    }

    /** A pack that puts the sun and moon straight under `directional_lights` is read the same. */
    @Test
    void bothSpellingsOfTheOrbitalBlockAreRead() {
        LightingDefinition flat = lighting(FLAT_LIGHTING);

        assertNotNull(flat.sunIlluminance());
        assertNotNull(flat.moonColour());
    }

    /**
     * Nothing a lighting file carries is named against the pack: the client draws all of it from 26.
     * The ambient and sky blocks light a physically based surface, the orbital lights and the
     * scattering terms the sky.
     */
    @Test
    void nothingTheClientDrawsIsNamedAgainstThePack(@TempDir Path root) throws IOException {
        BedrockPack pack = packHolding(root, Map.of("lighting/global.json", LIGHTING,
            "atmospherics/atmospherics.json", ATMOSPHERE));
        LightingDefinition.readAll(pack);
        AtmosphereDefinition.readAll(pack);

        assertTrue(pack.gaps().gaps().stream()
                .noneMatch(line -> line.trim().startsWith("lighting") || line.trim().startsWith("atmospherics")),
            "a lighting field or scattering term the client draws was named against the pack.");
    }

    /**
     * The ambient block is the floor of the ambient light, its colour kept as the file's bytes over
     * 255, and the sky block scales the sky's share. A file stating neither keeps Mojang's own white at
     * 0.02 lux and an intensity of one.
     */
    @Test
    void theAmbientFloorAndTheSkyIntensityAreRead() {
        LightingDefinition stated = lighting(LIGHTING);
        assertEquals(new LightingDefinition.Ambient(43 / 255f, 48 / 255f, 66 / 255f, 0.03f), stated.ambient(6000));
        assertEquals(0.8f, stated.skyIntensity(6000), 1e-6f);

        LightingDefinition bare = lighting(FLAT_LIGHTING);
        assertEquals(LightingDefinition.Ambient.VANILLA, bare.ambient(6000));
        assertEquals(1f, bare.skyIntensity(6000), 1e-6f);
    }

    /**
     * A collection stating each ranged field at either end of its range is read, and one stating a
     * field just outside it is dropped and named with the field, the value and the range.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "\"intensity\": 0.8 | \"intensity\": %s | sky.intensity | 0.1 | 1 | 0.0999999 | 1.000001",
        "\"illuminance\": 0.03 | \"illuminance\": %s | ambient.illuminance | 0 | 5 | -0.001 | 5.001",
        "\"desaturation\": 0.15 | \"desaturation\": %s | emissive.desaturation | 0 | 1 | -0.001 | 1.001",
        "\"0.00\": 80.0 | \"0.00\": %s | sun.illuminance | 0 | 110000 | -0.001 | 110001",
        "\"0.50\": 0.5 | \"0.50\": %s | moon.illuminance | 0 | 110000 | -0.001 | 110001",
        "\"orbital_offset_degrees\": 12.0 | \"orbital_offset_degrees\": %s | orbital_offset_degrees | 0 | 359.99"
            + " | -0.001 | 360"
    })
    void aValueOutsideItsRangeDropsTheWholeCollection(String stated, String form, String field, String lowest,
        String highest, String below, String above, @TempDir Path root) throws IOException {
        for (String kept : List.of(lowest, highest)) {
            assertNotNull(lighting(LIGHTING.replace(stated, form.formatted(kept))), field + " " + kept);
        }
        for (String dropped : List.of(below, above)) {
            BedrockPack pack = packHolding(root.resolve(dropped), Map.of("lighting/global.json",
                LIGHTING.replace(stated, form.formatted(dropped))));

            assertEquals(Map.of(), LightingDefinition.readAll(pack), field + " " + dropped);
            assertEquals(Map.of(), LightingDefinition.flashes(pack), field + " " + dropped);
            assertTrue(pack.gaps().answers().stream().anyMatch(line -> line.contains(field + " " + dropped
                + ": the input is outside of the accepted range [")), field + " " + dropped);
        }
    }

    /** A keyframed field holding something that is neither a number nor keyframes drops the collection. */
    @ParameterizedTest
    @ValueSource(strings = {"\"bright\"", "[1, 2]", "{}", "{\"noon\": 1}", "{\"0.0\": \"1\"}"})
    void anIlluminanceThatIsNeitherANumberNorKeyframesDropsTheCollection(String declared) {
        assertNull(lighting(LIGHTING.replace("\"illuminance\": 0.03", "\"illuminance\": " + declared)));
    }

    /** The sky's intensity may sweep the day like the ambient floor does. */
    @Test
    void theSkyIntensityFollowsItsCurve() {
        LightingDefinition swept = lighting(LIGHTING.replace("\"intensity\": 0.8",
            "\"intensity\": {\"0.0\": 0.2, \"0.5\": 0.6}"));

        assertEquals(0.2f, swept.skyIntensity(6000), 1e-6f);
        assertEquals(0.6f, swept.skyIntensity(18000), 1e-6f);
    }

    /** The ambient floor may sweep the day like the sun does. */
    @Test
    void theAmbientFloorFollowsItsCurve() {
        LightingDefinition swept = lighting(LIGHTING.replace("\"illuminance\": 0.03",
            "\"illuminance\": {\"0.0\": 0.01, \"0.5\": 0.05}"));
        assertEquals(0.01f, swept.ambient(6000).illuminance(), 1e-6f);
        assertEquals(0.02724f, swept.ambient(12000).illuminance(), 1e-5f);
        assertEquals(0.05f, swept.ambient(18000).illuminance(), 1e-6f);
    }

    /**
     * The directional light takes the hue of the light: the sun's colour while the sun is up, the
     * moon's once it is below the horizon, each the file's bytes over 255, and Mojang's #a3b6ff for a
     * moon the file states no colour for; a file stating no sun colour keeps Java's day light's hue. It is
     * that colour times the light's lux over 100, Java's whole noon light standing for Bedrock's 100 lux
     * sun and a file stating no sun colour taking Java's day light at a luminance of one:
     * the sun's 60 by day and the moon's 0.35 at night (Mojang's 0.4 for a file stating none). A file
     * stating no sun illuminance keeps Java's luminance by day.
     */
    @Test
    void theDirectionalLightTakesTheHueAndTheLuxOfTheSunOrTheMoon() {
        Vector3f violet = new Vector3f(0.478f, 0.478f, 1).mul(0.24f);
        LightingDefinition stated = lighting(FLAT_LIGHTING);
        float sun = luminance(new Vector3f(1, 238 / 255f, 196 / 255f));
        float moon = luminance(new Vector3f(150, 176, 255).div(255));
        assertHued(0.6f * sun, 238 / 255f, 196 / 255f,
            stated.at(new Vector3f(violet), 6000, 0, 0, 0.02f).directional());
        assertHued(0.0035f * moon, 176 / 150f, 255 / 150f,
            stated.at(new Vector3f(violet), 18000, (float) Math.PI, 0, 0.02f).directional());

        LightingDefinition plain = lighting(FLAT_LIGHTING
            .replace("\"illuminance\": 60.0, \"color\": [255, 238, 196]", "\"illuminance\": 60.0")
            .replace(",\n      \"moon\": {\"illuminance\": 0.35, \"color\": [150, 176, 255]}", ""));
        assertHued(0.6f, 1, 1 / 0.478f, plain.at(new Vector3f(violet), 6000, 0, 0, 0.02f).directional());
        assertHued(0.004f * luminance(new Vector3f(163, 182, 255).div(255)), 182 / 163f, 255 / 163f,
            plain.at(new Vector3f(violet), 18000, (float) Math.PI, 0, 0.02f).directional());

        LightingDefinition unlit = lighting(FLAT_LIGHTING.replace("\"illuminance\": 60.0, ", ""));
        assertHued(luminance(violet) * sun, 238 / 255f, 196 / 255f,
            unlit.at(new Vector3f(violet), 6000, 0, 0, 0.02f).directional());
    }

    /**
     * Weather takes the stated sun to `max(0, 1 - 2 k)` of its lux by the weather weight `k`, a quarter
     * of the way in giving half the noon sun's 60 lux and halfway in nothing, and turns its hue toward
     * `rain_sky_color`'s grey, 103 over 255, by `k`.
     */
    @Test
    void rainTakesTheDirectionalLightToNothing() {
        LightingDefinition stated = lighting(FLAT_LIGHTING);
        Vector3f violet = new Vector3f(0.478f, 0.478f, 1).mul(0.24f);
        assertEquals(0.3f, stated.at(violet, 6000, 0, 0.25f, 0.02f).brightness(), 1e-6f);
        assertEquals(0, stated.at(violet, 6000, 0, 0.5f, 0.02f).brightness(), 1e-6f);
        assertEquals(103 / 255f, stated.at(violet, 6000, 0, 1, 0.02f).hue().z, 1e-6f);
        assertEquals((238 / 255f + 103 / 255f) / 2, stated.at(violet, 6000, 0, 0.5f, 0.02f).hue().y, 1e-6f);
    }

    /**
     * The sun lights until it sets and the moon from the moment it rises, each faded over its last 5
     * degrees above the horizon by `y / cos 85`: Bedrock's sun at 12500 kept 0.912920 of its lux and its
     * moon at 13000 0.695010 (read from the Bedrock client 1.26.65.1).
     */
    @Test
    void theDirectionalLightFadesOverItsLastFiveDegrees() {
        LightingDefinition stated = lighting(FLAT_LIGHTING);
        Vector3f violet = new Vector3f(0.478f, 0.478f, 1).mul(0.24f);
        assertEquals(0.6f * 0.912920f, stated.at(violet, 12500, sunAngle(12500), 0, 0.02f).brightness(),
            1e-3f);
        assertEquals(0.0035f * 0.695010f, stated.at(violet, 13000, sunAngle(13000), 0, 0.02f).brightness(),
            1e-5f);
        assertEquals(0.6f, stated.at(violet, 12000, sunAngle(12000), 0, 0.02f).brightness(), 1e-6f);
    }

    /**
     * The sky ambient's strength takes the sun's and the moon's lux as the file states them, each faded
     * below the horizon by `(y + 0.5) / 0.5` of its own height, whichever the directional light is: at
     * 12500 Bedrock's sun of 20.0647 lux, its moon of 0.4 faded to 0.336347 and the 0.02 lux ambient gave
     * 0.25 x (20.0647 + 0.336347 + 0.02) = 5.10525 lux (read from the Bedrock client 1.26.65.1). A moon
     * stated at noon gives nothing, and rain leaves the strength alone.
     */
    @Test
    void theSkyAmbientsStrengthTakesTheSunAndTheMoonFadedBelowTheHorizon() {
        LightingDefinition stated = lighting(FLAT_LIGHTING.replace("\"illuminance\": 60.0", "\"illuminance\": 20.0647")
            .replace("\"illuminance\": 0.35", "\"illuminance\": 0.4"));
        Vector3f violet = new Vector3f(0.478f, 0.478f, 1).mul(0.24f);
        assertEquals(5.10525f, stated.at(violet, 12500, sunAngle(12500), 0, 0.02f).skyStrength(), 1e-4f);
        assertEquals(5.10525f, stated.at(violet, 12500, sunAngle(12500), 1, 0.02f).skyStrength(), 1e-4f);
        assertEquals(0.336347f, stated.moon(12500, sunAngle(12500) + (float) Math.PI).intensity(), 1e-4f);
        assertEquals(0.25f * (20.0647f + 0.02f), stated.at(violet, 6000, 0, 0, 0.02f).skyStrength(), 1e-5f);
    }

    /** Java's `SUN_ANGLE` at a tick of the clock, in radians. */
    private static float sunAngle(int tick) {
        return (float) (Keyframes.sunTurn(tick) * 2 * Math.PI);
    }

    private static float luminance(Vector3f colour) {
        return 0.2126f * colour.x + 0.7152f * colour.y + 0.0722f * colour.z;
    }

    private static void assertHued(float luminance, float green, float blue, Vector3f hued) {
        assertEquals(luminance, luminance(hued), 1e-6f);
        assertEquals(green, hued.y / hued.x, 1e-5f);
        assertEquals(blue, hued.z / hued.x, 1e-5f);
    }

    /** A biome's own collection reads its ambient and sky blocks like the whole-world one, naming nothing. */
    @Test
    void aBiomesAmbientAndSkyBlocksAreRead(@TempDir Path root) throws IOException {
        BedrockPack pack = packHolding(root, Map.of("lighting/glade.json", LIGHTING.replace(
            "minecraft:default_lighting", "tp:glade_lighting")));
        LightingDefinition glade = LightingDefinition.readAll(pack).get("tp:glade_lighting");

        assertEquals(List.of(), pack.gaps().gaps().stream().map(String::trim)
            .filter(line -> line.startsWith("lighting")).toList());
        assertEquals(0.03f, glade.at(new Vector3f(1), 6000, 0, 0, 0.02f).floor().illuminance(), 1e-6f);
    }

    /**
     * The sky ambient's strength takes the ambient illuminance it is handed, the whole-world
     * collection's, and not the biome collection's own, which sets only the floor (FINDINGS-RE 124.7).
     */
    @Test
    void theSkyAmbientsStrengthTakesTheWholeWorldsAmbientAndNotTheBiomesOwn() {
        LightingDefinition glade = lighting(LIGHTING.replace("minecraft:default_lighting", "tp:glade_lighting"));
        LightingDefinition.Moment moment = glade.at(new Vector3f(1), 18000, (float) Math.PI, 0, 0.02f);
        LightingDefinition.Moment owned = glade.at(new Vector3f(1), 18000, (float) Math.PI, 0, 0.03f);
        assertEquals(0.03f, moment.floor().illuminance(), 1e-6f);
        assertEquals(0.25f * 0.01f * glade.skyIntensity(18000), owned.skyStrength() - moment.skyStrength(), 1e-6f);
    }

    /**
     * The lighting of the biomes around the camera is blended by weight, number by number: a quarter of
     * a 5 lux pale sun and three quarters of a 100 lux white one give 76.25 lux, and the hue is the
     * weighed mean of the two colours.
     */
    @Test
    void aBlendWeighsEachBiomesLighting() {
        LightingDefinition.Ambient floor = LightingDefinition.Ambient.VANILLA;
        LightingDefinition.Moment.Blend blend = new LightingDefinition.Moment.Blend();
        blend.add(new LightingDefinition.Moment(new Vector3f(195 / 255f, 216 / 255f, 1), 0.05f, 1.25f, 0.6f, 0.2f,
            floor), 1);
        blend.add(new LightingDefinition.Moment(new Vector3f(1, 1, 1), 1, 25, 1, 0,
            new LightingDefinition.Ambient(
            0, 0, 1, 0.1f)), 3);
        LightingDefinition.Moment blended = blend.result();

        assertEquals(0.7625f, blended.brightness(), 1e-6f);
        assertEquals((1.25f + 75) / 4, blended.skyStrength(), 1e-5f);
        assertEquals((0.6f + 3) / 4, blended.skyIntensity(), 1e-6f);
        assertEquals(0.05f, blended.emissiveDesaturation(), 1e-6f);
        assertEquals((195 / 255f + 3) / 4, blended.hue().x, 1e-6f);
        assertEquals(0.25f, blended.floor().red(), 1e-6f);
        assertEquals((0.02f + 0.3f) / 4, blended.floor().illuminance(), 1e-6f);
        assertEquals(null, new LightingDefinition.Moment.Blend().result());
    }

    /** The End flash and the emissive desaturation are read for the client and the conversion. */
    @Test
    void theFlashAndTheEmissiveDesaturationAreRead(@TempDir Path root) throws IOException {
        assertEquals(0.15f, lighting(LIGHTING).emissiveDesaturation(), 1e-6f);
        assertEquals(new LightingDefinition.Flash(8f, 228f, 93f, 255f),
            LightingDefinition.flashes(packHolding(root, Map.of("lighting/global.json", LIGHTING)))
                .get(LightingDefinition.WHOLE_WORLD));
    }

    private static LightingDefinition lighting(String source) {
        return LightingDefinition.tryFrom(Json.parse(source).getAsJsonObject());
    }

    private static BedrockPack packHolding(Path root, Map<String, String> files) throws IOException {
        for (Map.Entry<String, String> entry : files.entrySet()) {
            Path file = root.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getValue(), StandardCharsets.UTF_8);
        }

        PackManifest manifest = PackManifest.tryFrom(Json.parse("""
            {
              "header": {"uuid": "00000000-0000-0000-0000-0000000000f9", "version": [1, 0, 0]},
              "modules": [{"type": "resources", "uuid": "00000000-0000-0000-0000-0000000000f8"}]
            }
            """).getAsJsonObject());
        return new BedrockPack(root, manifest, "test");
    }

    /**
     * The waveform is Bedrock's (FINDINGS-RE 124.3): `1 - (8p - 1)^2` to a fifth of the way, peaking at
     * an eighth, then `0.64 - 0.7155417613676878 sqrt(p - 0.2)`, which meets Bedrock's measured medians
     * (0.986 at 0.14, 0.320 at 0.40, 0.041 at 0.90) and is nothing at the end.
     */
    @Test
    void aFlashRisesToItsPeakAndFallsAsBedrocksFlashesDo() {
        assertEquals(0, LightingDefinition.Flash.waveform(0), 1e-6);
        assertEquals(0.96f, LightingDefinition.Flash.waveform(0.1f), 1e-6);
        assertEquals(1, LightingDefinition.Flash.waveform(0.125f), 1e-6);
        assertEquals(0.125f, LightingDefinition.Flash.PEAK, 1e-9);
        assertEquals(0.9856f, LightingDefinition.Flash.waveform(0.14f), 1e-4);
        assertEquals(0.64f, LightingDefinition.Flash.waveform(0.2f), 1e-6);
        assertEquals(0.64f - 0.7155417613676878f * (float) Math.sqrt(0.2), LightingDefinition.Flash.waveform(0.4f),
            1e-6);
        assertEquals(0.0412f, LightingDefinition.Flash.waveform(0.9f), 1e-3);
        assertEquals(0, LightingDefinition.Flash.waveform(0.99999f), 1e-3);
        assertEquals(0, LightingDefinition.Flash.waveform(1), 1e-6);
    }

    /**
     * A flash's light is its lux times the waveform, so Mojang's 3 lux peaks at 3 lux, and a third of
     * that while the ender dragon is alive in the End (FINDINGS-RE 124.5). It fades out over the last 5
     * degrees above the horizon.
     */
    @Test
    void aFlashsLightIsItsLuxAThirdOfItWhileTheDragonLivesAndFadesUnderFiveDegrees() {
        LightingDefinition.Flash mojangs = new LightingDefinition.Flash(3, 228, 93, 255);
        float[] high = {0, 1, 0};
        LightingDefinition.Orbital peak = mojangs.light(LightingDefinition.Flash.PEAK, high, false);
        assertEquals(3, peak.intensity(), 1e-6);
        assertEquals(1, mojangs.light(LightingDefinition.Flash.PEAK, high, true).intensity(), 1e-6);
        assertEquals(228 / 255f, peak.colour()[0], 1e-6);

        float low = (float) Math.sin(Math.toRadians(2.5));
        float across = (float) Math.sqrt(1 - low * low);
        assertEquals(1.5f, mojangs.light(LightingDefinition.Flash.PEAK, new float[] {across, low, 0}, false)
            .intensity(), 1e-2);
        assertEquals(0, mojangs.light(LightingDefinition.Flash.PEAK, new float[] {1, -0.1f, 0}, false).intensity(),
            1e-6);
        assertEquals(6, new LightingDefinition.Flash(6, 80, 200, 120).light(LightingDefinition.Flash.PEAK, high,
            false).intensity(), 1e-6);
    }

    /** With no flash stated, the End takes Mojang's 3 lux in Java's End sky light colour. */
    @Test
    void theFallbackFlashIsMojangsLuxInJavasColour() {
        LightingDefinition.Orbital peak = LightingDefinition.Flash.JAVA.light(LightingDefinition.Flash.PEAK,
            new float[] {0, 1, 0}, false);
        assertEquals(LightingDefinition.Flash.MOJANG_LUX, peak.intensity(), 1e-6);
        assertArrayEquals(new float[] {172 / 255f, 96 / 255f, 205 / 255f}, peak.colour(), 1e-6f);
    }
}
