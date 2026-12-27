package at.ioexception.mcaddon.sync;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackDiscovery;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A host turns guests away when a folder add-on changed on disk in a way that moves what it
 * registered, and serves it when the folder still reads as it did when the game started.
 */
class ServedArchivesTest {
    @TempDir
    Path folder;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void aFolderWhoseBlockStatesMovedNoLongerSyncsAsRegistered() throws IOException {
        Files.writeString(folder.resolve("manifest.json"), """
            {"format_version": 2,
             "header": {"uuid": "00000000-0000-0000-0000-00000000000a", "name": "Dyes", "version": [1, 0, 0],
                        "min_engine_version": [1, 21, 0]},
             "modules": [{"type": "data", "uuid": "00000000-0000-0000-0000-00000000000b", "version": [1, 0, 0]}]}
            """);
        Files.createDirectories(folder.resolve("blocks"));
        block("\"red\", \"blue\"");
        List<BedrockPack> registered = PackDiscovery.read(folder, "Dyes", new ArrayList<>());

        assertTrue(ServedArchives.syncsAsRegistered(folder, "Dyes", registered));
        block("\"red\", \"blue\", \"green\"");
        assertFalse(ServedArchives.syncsAsRegistered(folder, "Dyes", registered));
    }

    private void block(String colours) throws IOException {
        Files.writeString(folder.resolve("blocks/dye.json"), """
            {"format_version": "1.21.0",
             "minecraft:block": {"description": {"identifier": "tp:dye", "states": {"tp:colour": [%s]}},
                                 "components": {}}}
            """.formatted(colours));
    }
}
