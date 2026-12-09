package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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

    /** Between two stops a curve is straight, and the last stop runs into the first across midnight. */
    @Test
    void aCurveIsStraightBetweenItsStopsAndLoops() {
        // Stops at ticks 6000 and 18000.
        Keyframes curve = Keyframes.tryFrom(Json.parse("{\"0.0\": 0.0, \"0.5\": 12.0}"));

        assertEquals(6f, curve.at(12000).getFirst(), 1e-4);
        assertEquals(6f, curve.at(0).getFirst(), 1e-4);
        assertEquals(9f, curve.at(21000).getFirst(), 1e-4);
    }

    /** A pack that puts the sun and moon straight under `directional_lights` is read the same. */
    @Test
    void bothSpellingsOfTheOrbitalBlockAreRead() {
        LightingDefinition flat = lighting(FLAT_LIGHTING);

        assertNotNull(flat.sunIlluminance());
        assertNotNull(flat.moonColour());
    }

    /**
     * The ambient and sky blocks are named against the pack, and nothing the client draws is.
     *
     * Java's light map stays Java's own, so the ambient light and the sky intensity reach nothing.
     * The orbital lights and the scattering terms are drawn by the client from 26.
     */
    @Test
    void whatNothingDrawsIsNamedAgainstThePack(@TempDir Path root) throws IOException {
        BedrockPack pack = packHolding(root, Map.of("lighting/global.json", LIGHTING,
            "atmospherics/atmospherics.json", ATMOSPHERE));
        LightingDefinition.readAll(pack);
        AtmosphereDefinition.readAll(pack);

        assertEquals(List.of("lighting ambient", "lighting sky"), pack.gaps().gaps().stream()
            .map(String::trim).filter(line -> line.startsWith("lighting"))
            .map(line -> line.split(" x")[0]).sorted().toList());
        assertTrue(pack.gaps().gaps().stream()
                .noneMatch(line -> line.trim().startsWith("atmospherics")),
            "a scattering term the client draws was named against the pack.");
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
}
