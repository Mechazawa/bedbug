package at.ioexception.mcaddon.bedrock.water;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the water pass draws of a pack's water files, and what it names against the pack. */
class WaterSettingsTest {

    private static final String WATER = """
        {
          "format_version": "1.21.120",
          "minecraft:water_settings": {
            "description": {"identifier": "tp:lake"},
            "particle_concentrations": {"chlorophyll": 1.4, "cdom": 6.0},
            "caustics": {"enabled": true, "scale": 1.5},
            "waves": {"enabled": true, "frequency": 0.8},
            "biome_water_color_contribution": 0.6
          }
        }
        """;

    @Test
    void everySettingIsReadAndNoneIsNamed(@TempDir Path root) throws IOException {
        BedrockPack pack = packHolding(root, Map.of("water/water.json", WATER));
        WaterSettings.report(pack);

        assertNamed(pack, "water caustics", false);
        assertNamed(pack, "water waves", false);
        assertNamed(pack, "water particle_concentrations", false);
        assertNamed(pack, "water biome_water_color_contribution", false);
        assertEquals("tp:lake", WaterSettings.wholeWorld(pack));
        WaterSettings.Waves waves = WaterSettings.Waves.DEFAULT;
        assertEquals(new WaterSettings("tp:lake", 6, 1.4f, 0, 0.6f,
            new WaterSettings.Waves(true, waves.depth(), 0.8f, waves.frequencyScaling(), waves.mix(), waves.octaves(),
                waves.pull(), waves.shape(), waves.speed(), waves.speedScaling()),
            new WaterSettings.Caustics(true, 0.09f, 1, 1.5f, null)), WaterSettings.readAll(pack).get("tp:lake"));
    }

    private static void assertNamed(BedrockPack pack, String opening, boolean named) {
        boolean found = pack.gaps().gaps().stream().anyMatch(line -> line.trim().startsWith(opening));
        if (named) {
            assertTrue(found, opening + " was dropped without being named.");
        } else {
            assertFalse(found, opening + " is drawn and was named as dropped.");
        }
    }

    private static BedrockPack packHolding(Path root, Map<String, String> files) throws IOException {
        for (Map.Entry<String, String> entry : files.entrySet()) {
            Path file = root.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getValue(), StandardCharsets.UTF_8);
        }

        PackManifest manifest = PackManifest.tryFrom(Json.parse("""
            {
              "header": {"uuid": "00000000-0000-0000-0000-0000000000fb", "version": [1, 0, 0]},
              "modules": [{"type": "resources", "uuid": "00000000-0000-0000-0000-0000000000fa"}]
            }
            """).getAsJsonObject());
        return new BedrockPack(root, manifest, "test");
    }
}
