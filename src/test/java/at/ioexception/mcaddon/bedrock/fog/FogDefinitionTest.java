package at.ioexception.mcaddon.bedrock.fog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What a pack's `fogs/*.json` becomes.
 *
 * The two distances mean different things depending on one word in the file, and the colour is
 * written in two shapes, so a file read the wrong way puts the fog either on the player's nose or
 * past the horizon with nothing saying which.
 */
class FogDefinitionTest {
    private static final float TOLERANCE = 1e-4f;

    @TempDir
    Path directory;

    @Test
    void readsTheAirFogAPackDescribes() throws IOException {
        FogDefinition fog = read("""
            {
              "format_version": "1.16.100",
              "minecraft:fog_settings": {
                "description": {"identifier": "test:dusk"},
                "distance": {
                  "air": {
                    "fog_start": 0.2,
                    "fog_end": 0.8,
                    "fog_color": "#FF8000",
                    "render_distance_type": "render"
                  }
                }
              }
            }
            """);

        assertEquals("test:dusk", fog.identifier());
        assertEquals(1f, fog.air().red(), TOLERANCE);
        assertEquals(0.5019f, fog.air().green(), TOLERANCE);
        assertEquals(0f, fog.air().blue(), TOLERANCE);
        assertTrue(fog.air().scaledToRenderDistance());
    }

    /** `render` makes the distances a multiple of the render distance; `fixed` makes them blocks. */
    @Test
    void resolvesTheDistancesAgainstTheRenderDistanceOnlyWhenAsked() throws IOException {
        FogDefinition scaled = read(file("test:scaled", "0.25", "0.75", "render"));
        assertEquals(32f, scaled.air().inBlocks(128f).start(), TOLERANCE);
        assertEquals(96f, scaled.air().inBlocks(128f).end(), TOLERANCE);

        FogDefinition fixed = read(file("test:fixed", "8", "40", "fixed"));
        assertEquals(8f, fixed.air().inBlocks(128f).start(), TOLERANCE);
        assertEquals(40f, fixed.air().inBlocks(128f).end(), TOLERANCE);
    }

    /** A colour written as three numbers is a fraction of full, which is what the format's own are. */
    @Test
    void readsAColourWrittenAsNumbers() throws IOException {
        FogDefinition fog = read("""
            {
              "minecraft:fog_settings": {
                "description": {"identifier": "test:numbers"},
                "distance": {"air": {"fog_color": [0.25, 0.5, 1.0]}}
              }
            }
            """);

        assertEquals(0.25f, fog.air().red(), TOLERANCE);
        assertEquals(0.5f, fog.air().green(), TOLERANCE);
        assertEquals(1f, fog.air().blue(), TOLERANCE);
    }

    @Test
    void readsAFileThatNamesOnlyWaterFogAndNothingFromOneNamingNone() throws IOException {
        FogDefinition water = read("""
            {
              "minecraft:fog_settings": {
                "description": {"identifier": "test:water_only"},
                "distance": {"water": {"fog_start": 0.1, "fog_end": 0.4}}
              }
            }
            """);
        assertNull(water.air());
        assertEquals(51.2f, water.water().inBlocks(128f).end(), TOLERANCE);
        assertNull(read("{\"format_version\": \"1.16.100\"}"));
    }

    @Test
    void survivesTheWire() throws IOException {
        FogDefinition sent = read(file("test:sent", "0.1", "0.9", "fixed"));

        assertEquals(sent, FogDefinition.decode(sent.encode()));
        assertNull(FogDefinition.decode(""));
    }

    private static String file(String identifier, String start, String end, String type) {
        return "{\"minecraft:fog_settings\": {\"description\": {\"identifier\": \"" + identifier
            + "\"}, \"distance\": {\"air\": {\"fog_start\": " + start + ", \"fog_end\": " + end
            + ", \"fog_color\": \"#102030\", \"render_distance_type\": \"" + type + "\"}}}}";
    }

    @Test
    void readsTheOtherMediaAndSurvivesTheNetwork() throws IOException {
        FogDefinition fog = read("""
            {
              "minecraft:fog_settings": {
                "description": {"identifier": "test:media"},
                "distance": {
                  "air": {"fog_start": 0.2, "fog_end": 0.8, "fog_color": "#FF8000"},
                  "lava": {"fog_start": 0, "fog_end": 4, "fog_color": "#991a00", "render_distance_type": "fixed"},
                  "lava_resistance": {"fog_start": 1, "fog_end": 12, "fog_color": "#ffaa00",
                    "render_distance_type": "fixed"},
                  "powder_snow": {"fog_start": 0, "fog_end": 0.5, "fog_color": "#e0f0ff"},
                  "weather": {"fog_start": 0.1, "fog_end": 0.5, "fog_color": "#5a5a5a"}
                }
              }
            }
            """);

        FogDefinition sent = FogDefinition.decode(fog.encode());
        assertEquals(4f, sent.lava(false).end(), TOLERANCE);
        assertEquals(12f, sent.lava(true).end(), TOLERANCE);
        assertEquals(64f, sent.powderSnow().inBlocks(128f).end(), TOLERANCE);
        assertEquals(0.5f * 128f, sent.weather().inBlocks(128f).end(), TOLERANCE);
        assertNull(read(file("test:plain", "0", "1", "fixed")).weather());
        assertNull(read(file("test:plain", "0", "1", "fixed")).lava(true));
    }

    /**
     * The progress runs from nothing to `mid_percent` at `mid_seconds` and on to whole at `max_seconds`,
     * never under `min_percent`, as the Bedrock client reads a transition: 0.6 x 2 / 4 = 0.3 after two
     * seconds, held at 0.2 until 0.2 x 4 / 0.6 = 1.33 seconds.
     */
    @Test
    void aWaterTransitionClearsFromNothingAndNeverUnderItsLeast() throws IOException {
        FogDefinition fog = read("""
            {
              "minecraft:fog_settings": {
                "description": {"identifier": "test:clearing"},
                "distance": {
                  "water": {"fog_start": 0, "fog_end": 40, "render_distance_type": "fixed",
                    "transition_fog": {
                      "init_fog": {"fog_start": 0, "fog_end": 0, "render_distance_type": "fixed"},
                      "min_percent": 0.2, "mid_seconds": 4, "mid_percent": 0.6, "max_seconds": 12}}
                }
              }
            }
            """);

        FogDefinition.Transition transition = FogDefinition.decode(fog.encode()).transition();
        assertEquals(0.2f, transition.progress(0f), TOLERANCE);
        assertEquals(0.2f, transition.progress(1f), TOLERANCE);
        assertEquals(0.3f, transition.progress(2f), TOLERANCE);
        assertEquals(0.8f, transition.progress(8f), TOLERANCE);
        assertEquals(1f, transition.progress(20f), TOLERANCE);
        assertEquals(12f, transition.after(2f, fog.water(), 128f).end(), TOLERANCE);
        // Mojang's own numbers: 0.25 until 2.08 seconds, then 0.12 a second to 0.6 at five.
        FogDefinition.Transition mojangs = new FogDefinition.Transition(fog.water(), 0.25f, 5f, 0.6f, 30f);
        assertEquals(0.25f, mojangs.progress(2f), TOLERANCE);
        assertEquals(0.48f, mojangs.progress(4f), TOLERANCE);
        assertEquals(0.84f, mojangs.progress(20f), TOLERANCE);
        assertNull(read(file("test:plain", "0", "1", "fixed")).transition());
    }

    @Test
    void mixesTwoFogsByWeight() {
        FogDefinition.Medium dry = new FogDefinition.Medium(1f, 0f, 0f, 0f, 100f, false);
        FogDefinition.Medium wet = new FogDefinition.Medium(0f, 0f, 1f, 20f, 60f, false);
        FogDefinition.Medium half = dry.mix(wet, 0.5f);

        assertEquals(0.5f, half.red(), TOLERANCE);
        assertEquals(0.5f, half.blue(), TOLERANCE);
        assertEquals(10f, half.start(), TOLERANCE);
        assertEquals(80f, half.end(), TOLERANCE);
    }

    private FogDefinition read(String source) throws IOException {
        Path file = directory.resolve("fog.json");
        Files.writeString(file, source);
        return FogDefinition.tryFrom(file);
    }
}
