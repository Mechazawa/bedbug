package at.ioexception.mcaddon.pack;

import at.ioexception.mcaddon.bedrock.AtmosphereDefinition;
import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.MojangCopy;
import at.ioexception.mcaddon.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bedrock's own resource pack lies under the add-ons as Bedrock stacks it: a file an add-on ships at
 * the same path hides Mojang's, and Mojang's entries are read as they are rather than left to Java as
 * a copy. The files here are written in this test.
 */
class MojangsPackTest {
    private static final String SKY = """
        {"minecraft:atmosphere_settings": {"description": {"identifier": "minecraft:default_atmospherics"},
          "sky_zenith_color": "#4060c0", "sky_horizon_color": "#a0b0d0"}}
        """;

    @TempDir
    Path directory;

    private Path write(String pack, String path, String text) throws IOException {
        Path file = directory.resolve(pack).resolve(path);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, text);
    }

    @Test
    void aFileAnAddOnShipsAtTheSamePathHidesMojangs() throws IOException {
        write("mojang", "water/water.json", "{}");
        write("mojang", "water/cold_water.json", "{}");
        write("addon", "water/water.json", "{}");
        BedrockPack addon = new BedrockPack(directory.resolve("addon"), null, "addon");

        BedrockPack mojangs = BedrockPack.mojangs(directory.resolve("mojang"), List.of(addon));

        assertEquals(List.of(directory.resolve("mojang/water/cold_water.json")), mojangs.list("water", ".json"));
    }

    @Test
    void mojangsOwnEntryIsReadWhereAnAddOnsCopyOfItIsLeftToJava() throws IOException {
        write("mojang", "atmospherics/atmospherics.json", SKY);
        write("addon", "atmospherics/atmospherics.json", SKY);
        var body = Json.parseObject(directory.resolve("mojang/atmospherics/atmospherics.json"))
            .get("minecraft:atmosphere_settings");

        try (MojangCopy.Mark ignored = MojangCopy.ATMOSPHERICS.markForTest("minecraft:default_atmospherics", body)) {
            BedrockPack copy = new BedrockPack(directory.resolve("addon"), null, "addon");
            BedrockPack mojangs = BedrockPack.mojangs(directory.resolve("mojang"), List.of());

            assertTrue(AtmosphereDefinition.readAll(copy).isEmpty());
            assertTrue(AtmosphereDefinition.readAll(mojangs).containsKey("minecraft:default_atmospherics"));
        }
    }

    @Test
    void aGameBiomeNamedByItsBedrockNameIsJavasBiome() throws IOException {
        write("mojang", "biomes/ice_plains_spikes.client_biome.json", """
            {"minecraft:client_biome": {"description": {"identifier": "minecraft:ice_plains_spikes"},
              "components": {"minecraft:atmosphere_identifier": {"atmosphere_identifier": "minecraft:cold"}}}}
            """);
        BedrockPack mojangs = BedrockPack.mojangs(directory.resolve("mojang"), List.of());

        assertEquals("minecraft:cold", ClientBiomeDefinition.collectionsNamed(mojangs, "minecraft",
            "atmosphere_identifier").get("minecraft:ice_spikes"));
    }
}
