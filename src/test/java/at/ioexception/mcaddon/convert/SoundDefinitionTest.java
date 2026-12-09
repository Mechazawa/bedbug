package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.registry.AddonSounds;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class SoundDefinitionTest {
    private static final String DEFINITIONS = """
        {
          "sound_definitions": {
            "tp:far": {
              "subtitle": "subtitles.tp.far",
              "min_distance": 4.0,
              "max_distance": 24.0,
              "sounds": ["sounds/tp/chime"]
            },
            "tp:plain": {
              "min_distance": null,
              "max_distance": null,
              "sounds": ["sounds/tp/chime"]
            }
          }
        }
        """;

    @Test
    void subtitleAndMaxDistanceReachJavasSoundsJson(@TempDir Path root) throws IOException {
        JsonObject events = convert(root);

        JsonObject far = events.getAsJsonObject("far");
        assertEquals("subtitles.tp.far", far.get("subtitle").getAsString());
        assertEquals(24, far.getAsJsonArray("sounds").get(0).getAsJsonObject()
            .get("attenuation_distance").getAsInt());

        JsonObject plain = events.getAsJsonObject("plain");
        assertFalse(plain.has("subtitle"));
        assertFalse(plain.getAsJsonArray("sounds").get(0).getAsJsonObject().has("attenuation_distance"));
    }

    @Test
    void aFullVolumeRadiusIsTheReferenceDistanceHeldInsideTheGreatest(@TempDir Path root) throws IOException {
        convert(root);
        AddonSounds.readRanges(List.of(new ConvertedPack(pack(root), List.of(), root, "tp", Map.of(), Map.of(),
            Map.of(), List.of(), Map.of())));

        assertEquals(Float.valueOf(4f), AddonSounds.referenceDistance(Identifier.parse("tp:far"), 24));
        assertEquals(Float.valueOf(3f - 1 / 16f), AddonSounds.referenceDistance(Identifier.parse("tp:far"), 3));
        assertNull(AddonSounds.referenceDistance(Identifier.parse("tp:plain"), 24));
    }

    private static JsonObject convert(Path root) throws IOException {
        Path sounds = root.resolve("sounds/tp");
        Files.createDirectories(sounds);
        Files.write(sounds.resolve("chime.ogg"), new byte[] {1});
        Files.writeString(root.resolve("sounds/sound_definitions.json"), DEFINITIONS, StandardCharsets.UTF_8);

        Path output = root.resolve("out");
        new PackConverter.Sounds("tp").convert(pack(root), PackOutput.open(output, "test"));
        return Json.parseObject(output.resolve("assets/tp/sounds.json"));
    }

    private static BedrockPack pack(Path root) {
        PackManifest manifest = PackManifest.tryFrom(Json.parse("""
            {
              "header": {"uuid": "00000000-0000-0000-0000-0000000000fb", "version": [1, 0, 0]},
              "modules": [{"type": "resources", "uuid": "00000000-0000-0000-0000-0000000000fa"}]
            }
            """).getAsJsonObject());
        return new BedrockPack(root, manifest, "test");
    }
}
