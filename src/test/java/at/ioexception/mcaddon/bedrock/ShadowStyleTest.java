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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ShadowStyleTest {
    @Test
    void blockyShadowsAndTheirTexelSizeAreRead(@TempDir Path root) throws IOException {
        assertEquals(Optional.of(new ShadowStyle(true, 32)), ShadowStyle.of(packHolding(root, """
            {"format_version": "1.21.80",
             "minecraft:shadow_settings": {"shadow_style": "blocky_shadows", "texel_size": 32}}
            """)));
    }

    /** Mojang's page: soft shadows when no style is stated; the size is left to the player's option. */
    @Test
    void aStyleLeftOutIsSoft(@TempDir Path root) throws IOException {
        assertEquals(Optional.of(new ShadowStyle(false, null)),
            ShadowStyle.of(packHolding(root, "{\"minecraft:shadow_settings\": {}}")));
    }

    /** With no file in any pack Bedrock draws blocky shadows. */
    @Test
    void aPackWithNoShadowsFileStatesNothingAndBedrocksOwnStyleIsBlocky(@TempDir Path root) throws IOException {
        BedrockPack pack = packHolding(root, null);
        assertEquals(Optional.empty(), ShadowStyle.of(pack));
        assertEquals(new ShadowStyle(true, null), ShadowStyle.of(java.util.List.of()));
    }

    @Test
    void aPacksTexelSizeHoldsUnlessItStatesNoneOrThePlayerOverridesIt() {
        assertEquals(32, new ShadowStyle(true, 32).texels(16, false));
        assertEquals(64, new ShadowStyle(true, 32).texels(64, true));
        assertEquals(16, new ShadowStyle(true, null).texels(16, false));
    }

    private static BedrockPack packHolding(Path root, String shadows) throws IOException {
        if (shadows != null) {
            Path file = root.resolve("shadows/global.json");
            Files.createDirectories(file.getParent());
            Files.writeString(file, shadows, StandardCharsets.UTF_8);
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
