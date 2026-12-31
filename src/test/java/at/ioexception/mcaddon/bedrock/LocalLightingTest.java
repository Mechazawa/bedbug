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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LocalLightingTest {
    /**
     * FINDINGS-RE 117.6.4: only `point_light` makes a light, in its `light_color` written as `#rrggbb`
     * or three bytes, white where none is written. An entry naming no `light_type` makes none and still
     * colours (FINDINGS-RE 125.1).
     */
    @Test
    void aPointLightTakesItsColourAndAStaticLightIsNone(@TempDir Path root) throws IOException {
        assertEquals(Map.of(
                "minecraft:soul_lantern", new LocalLighting.Light(true, 0xFF0000),
                "tp:lamp", new LocalLighting.Light(true, 0x00FF00),
                "minecraft:sea_lantern", new LocalLighting.Light(true, 0xFFFFFF),
                "minecraft:end_rod", new LocalLighting.Light(false, 0xFFFFFF),
                "minecraft:verdant_froglight", new LocalLighting.Light(false, 0xFF8014)),
            LocalLighting.of(packHolding(root, """
                {"format_version": "1.21.120",
                 "minecraft:local_light_settings": {
                   "minecraft:soul_lantern": {"light_color": "#FF0000", "light_type": "point_light"},
                   "tp:lamp": {"light_color": [0, 255, 0], "light_type": "point_light"},
                   "minecraft:sea_lantern": {"light_type": "point_light"},
                   "minecraft:end_rod": {"light_type": "static_light"},
                   "minecraft:verdant_froglight": {"light_color": "#FF8014"}}}
                """)).blocks());
    }

    @Test
    void aPackWithNoLocalLightingNamesNoBlock(@TempDir Path root) throws IOException {
        assertEquals(LocalLighting.NONE, LocalLighting.of(packHolding(root, null)));
    }

    private static BedrockPack packHolding(Path root, String lighting) throws IOException {
        if (lighting != null) {
            Path file = root.resolve("local_lighting/local_lighting.json");
            Files.createDirectories(file.getParent());
            Files.writeString(file, lighting, StandardCharsets.UTF_8);
        }
        PackManifest manifest = PackManifest.tryFrom(Json.parse("""
            {
              "header": {"uuid": "00000000-0000-0000-0000-0000000000fd", "version": [1, 0, 0]},
              "modules": [{"type": "resources", "uuid": "00000000-0000-0000-0000-0000000000fc"}]
            }
            """).getAsJsonObject());
        return new BedrockPack(root, manifest, "test");
    }
}
