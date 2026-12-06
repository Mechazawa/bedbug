package at.ioexception.mcaddon.bedrock.water;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.registry.AddonEntities;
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
    void theWavesAndTheCausticsAreNamedAndTheWaterIsNot(@TempDir Path root) throws IOException {
        BedrockPack pack = packHolding(root, Map.of("water/water.json", WATER));
        WaterSettings.report(pack);

        assertNamed("water caustics", true);
        assertNamed("water waves", true);
        assertNamed("water particle_concentrations", false);
        assertNamed("water biome_water_color_contribution", false);
        assertEquals("tp:lake", WaterSettings.wholeWorld(pack));
        assertEquals(new WaterSettings("tp:lake", 6, 1.4f, 0, 0.6f), WaterSettings.readAll(pack).get("tp:lake"));
    }

    private static void assertNamed(String opening, boolean named) {
        boolean found = AddonEntities.report().stream().anyMatch(line -> line.trim().startsWith(opening));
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
