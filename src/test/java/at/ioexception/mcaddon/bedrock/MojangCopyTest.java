package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.registry.AddonFogs;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Entries a pack copies unchanged from one of Mojang's own files are left to Java, and an entry
 * that differs is applied whole.
 *
 * No file here is Mojang's, so each test marks an entry written here as Mojang's for as long as it
 * runs, and marks a second entry's other form so that the entry the pack ships differs from it.
 */
class MojangCopyTest {
    @TempDir
    Path root;

    private final List<MojangCopy.Mark> marks = new ArrayList<>();

    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @org.junit.jupiter.api.AfterEach
    void unmark() {
        for (MojangCopy.Mark mark : marks) mark.close();
    }

    /** The form and the hash `tools/mojang/fingerprints.py --hash` prints for the same text. */
    @Test
    void aValueIsHashedAsTheGeneratorHashesIt() {
        JsonElement value = Json.parse("""
            {
              // a comment
              "b": [1.0, 0.10, 1e2, -0.0, 3, true, null, "a\\"b\\\\c"],
              "a": {"z": 2.50, "y": "ünï"}
            }
            """);

        assertEquals("{\"a\":{\"y\":\"ünï\",\"z\":2.5},\"b\":[1,0.1,100,0,3,true,null,\"a\\\"b\\\\c\"]}",
            MojangCopy.canonical(value));
        assertEquals("7458c38779d36c18", MojangCopy.fingerprint(value));
    }

    @Test
    void aMobsSoundsEntryCopiedFromMojangIsLeftOut() throws IOException {
        BedrockPack pack = pack(Map.of("sounds.json", """
            {"entity_sounds": {"entities": {
              "cow": {"volume": 0.4, "events": {"ambient": "mob.cow.say"}},
              "pig": {"volume": 0.9, "events": {"ambient": "mob.pig.say"}}
            }}}
            """));
        JsonObject entities = Json.parseObject(root.resolve("sounds.json"))
            .getAsJsonObject("entity_sounds").getAsJsonObject("entities");
        mark(MojangCopy.ENTITY_SOUNDS, "cow", entities.get("cow"));
        mark(MojangCopy.ENTITY_SOUNDS, "pig",
            Json.parse("{\"volume\": 1.0, \"events\": {\"ambient\": \"mob.pig.say\"}}"));

        assertEquals(List.of("pig"), List.copyOf(EntitySounds.readChanged(pack).keySet()));
        assertEquals(2, EntitySounds.readAll(pack).size());
        assertReported("sounds.json entry for cow");
    }

    @Test
    void anAttachableCopiedFromMojangIsLeftOut() throws IOException {
        String helmet = """
            {"format_version": "1.10.0", "minecraft:attachable": {"description": {
              "identifier": "minecraft:%s", "geometry": {"default": "geometry.humanoid.armor.helmet"},
              "render_controllers": ["controller.render.armor"]}}}
            """;
        BedrockPack pack = pack(Map.of("attachables/diamond_helmet.json", helmet.formatted("diamond_helmet"),
            "attachables/iron_helmet.json", helmet.formatted("iron_helmet").replace("armor\"]", "armor.iron\"]")));
        mark(MojangCopy.ATTACHABLE, "minecraft:diamond_helmet", Json.parseObject(
            root.resolve("attachables/diamond_helmet.json")).get("minecraft:attachable"));
        mark(MojangCopy.ATTACHABLE, "minecraft:iron_helmet",
            Json.parse(helmet.formatted("iron_helmet")).getAsJsonObject().get("minecraft:attachable"));

        assertEquals(List.of("minecraft:iron_helmet"), List.copyOf(BedrockAssets.read(pack).attachables().keySet()));
        assertReported("attachable minecraft:diamond_helmet");
    }

    @Test
    void aGameBiomeKeepsItsFogWhereThePackCopiedMojangsEntryAndFog() throws IOException {
        String fog = """
            {"minecraft:fog_settings": {"description": {"identifier": "minecraft:fog_%s"},
              "distance": {"lava": {"fog_start": 0, "fog_end": %s, "fog_color": "#ff0000",
                "render_distance_type": "fixed"}}}}
            """;
        BedrockPack pack = pack(Map.of(
            "fogs/plains.json", fog.formatted("plains", "2"),
            "fogs/desert.json", fog.formatted("desert", "3"),
            "biomes_client.json", """
                {"biomes": {"plains": {"fog_identifier": "minecraft:fog_plains"},
                  "desert": {"fog_identifier": "minecraft:fog_desert"}}}
                """));
        mark(MojangCopy.FOG, "minecraft:fog_plains", settings("fogs/plains.json"));
        mark(MojangCopy.FOG, "minecraft:fog_desert", settings("fogs/plains.json"));
        mark(MojangCopy.BIOME_FOG, "plains", Json.parse("\"minecraft:fog_plains\""));
        mark(MojangCopy.BIOME_FOG, "desert", Json.parse("\"minecraft:fog_desert\""));

        AddonFogs.register(List.of(new ConvertedPack(pack, List.of(), root, "tp", Map.of(), Map.of(),
            Map.of(), List.of(), Map.of())));

        assertNull(AddonFogs.forBiome("minecraft:plains"));
        assertNotNull(AddonFogs.forBiome("minecraft:desert"));
        assertNotNull(AddonFogs.definitionOf("minecraft:fog_plains"), "a /fog naming the copy still finds it");
        assertReported("fog of biome plains");
    }

    @Test
    void aLightingOrAtmosphereFileCopiedFromMojangIsLeftOut() throws IOException {
        String lighting = """
            {"minecraft:lighting_settings": {"description": {"identifier": "minecraft:%s"},
              "directional_lights": {"flash": {"illuminance": %s, "color": [80, 200, 120]}}}}
            """;
        String atmosphere = """
            {"minecraft:atmosphere_settings": {"description": {"identifier": "minecraft:%s"},
              "sky_zenith_color": "%s"}}
            """;
        BedrockPack pack = pack(Map.of(
            "lighting/end.json", lighting.formatted("end_lighting", "3"),
            "lighting/global.json", lighting.formatted("default_lighting", "6"),
            "atmospherics/global.json", atmosphere.formatted("default_atmospherics", "#102030")));
        mark(MojangCopy.LIGHTING, "minecraft:end_lighting", Json.parseObject(root.resolve("lighting/end.json"))
            .get("minecraft:lighting_settings"));
        mark(MojangCopy.LIGHTING, "minecraft:default_lighting", Json.parseObject(root.resolve("lighting/end.json"))
            .get("minecraft:lighting_settings"));
        mark(MojangCopy.ATMOSPHERICS, "minecraft:default_atmospherics",
            Json.parseObject(root.resolve("atmospherics/global.json")).get("minecraft:atmosphere_settings"));

        assertEquals(List.of("minecraft:default_lighting"), List.copyOf(LightingDefinition.flashes(pack).keySet()));
        assertEquals(List.of("minecraft:default_lighting"), List.copyOf(LightingDefinition.readAll(pack).keySet()));
        assertTrue(AtmosphereDefinition.readAll(pack).isEmpty());
        assertReported("lighting minecraft:end_lighting");
        assertReported("atmospherics minecraft:default_atmospherics");
    }

    /**
     * Every entry of the current Mojang files read the way the mod reads a pack's copy matches the
     * shipped table, which says the generator and this reader agree on Mojang's own text.
     */
    @Test
    void everyEntryOfMojangsCurrentFilesIsInTheTable() throws IOException {
        Path samples = samples();
        assumeTrue(samples != null, "no bedrock-samples checkout under scratchpad/");
        Path resources = samples.resolve("resource_pack");

        int checked = 0;
        for (Map.Entry<String, JsonElement> mob : Json.parseObject(resources.resolve("sounds.json"))
            .getAsJsonObject("entity_sounds").getAsJsonObject("entities").entrySet()) {
            assertTrue(MojangCopy.ENTITY_SOUNDS.matches(mob.getKey(), mob.getValue()), mob.getKey());
            checked++;
        }
        for (String[] kind : new String[][] {{"attachables", "minecraft:attachable"},
            {"fogs", "minecraft:fog_settings"}, {"lighting", "minecraft:lighting_settings"},
            {"atmospherics", "minecraft:atmosphere_settings"}}) {
            MojangCopy copy = switch (kind[0]) {
                case "attachables" -> MojangCopy.ATTACHABLE;
                case "fogs" -> MojangCopy.FOG;
                case "lighting" -> MojangCopy.LIGHTING;
                default -> MojangCopy.ATMOSPHERICS;
            };
            try (var files = Files.list(resources.resolve(kind[0]))) {
                for (Path file : files.filter(path -> path.toString().endsWith(".json")).toList()) {
                    JsonObject body = Json.parseObject(file).getAsJsonObject(kind[1]);
                    String identifier = body.getAsJsonObject("description").get("identifier").getAsString();
                    assertTrue(copy.matches(identifier, body), file.toString());
                    checked++;
                }
            }
        }
        JsonObject saturation = Json.parseObject(samples.resolve("behavior_pack/entities/player.json"))
            .getAsJsonObject("minecraft:entity").getAsJsonObject("components")
            .getAsJsonObject("minecraft:player.saturation");
        assertTrue(MojangCopy.PLAYER.matches("minecraft:player.saturation max", saturation.get("max")));
        assertFalse(MojangCopy.PLAYER.matches("minecraft:player.saturation max", Json.parse("19")));
        assertTrue(checked > 200, "only " + checked + " entries checked");
    }

    private void mark(MojangCopy copy, String id, JsonElement value) {
        marks.add(copy.markForTest(id, value));
    }

    private JsonElement settings(String file) throws IOException {
        return Json.parseObject(root.resolve(file)).get("minecraft:fog_settings");
    }

    private static void assertReported(String entry) {
        assertTrue(AddonEntities.answers().stream().anyMatch(line -> line.trim().equals(entry)),
            entry + " is not among " + AddonEntities.answers());
    }

    private static Path samples() {
        for (Path at = Path.of("").toAbsolutePath(); at != null; at = at.getParent()) {
            Path samples = at.resolve("scratchpad/bedrock/bedrock-samples");
            if (Files.isDirectory(samples.resolve("resource_pack"))) return samples;
        }
        return null;
    }

    private BedrockPack pack(Map<String, String> files) throws IOException {
        for (Map.Entry<String, String> entry : files.entrySet()) {
            Path file = root.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, entry.getValue(), StandardCharsets.UTF_8);
        }
        PackManifest manifest = PackManifest.tryFrom(Json.parse("""
            {
              "header": {"uuid": "00000000-0000-0000-0000-0000000000e9", "version": [1, 0, 0]},
              "modules": [{"type": "resources", "uuid": "00000000-0000-0000-0000-0000000000e8"}]
            }
            """).getAsJsonObject());
        return new BedrockPack(root, manifest, "test");
    }
}
