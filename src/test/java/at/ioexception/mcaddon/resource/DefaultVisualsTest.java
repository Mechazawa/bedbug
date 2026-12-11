package at.ioexception.mcaddon.resource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Mojang's default visuals are fetched file by file into a folder of their commit, and a file is kept
 * only when its bytes match the SHA-256 listed beside it. The bytes here are made up.
 */
class DefaultVisualsTest {
    private static final byte[] WATER = "{\"water\": 1}".getBytes(StandardCharsets.UTF_8);
    private static final byte[] SKY = "{\"sky\": 2}".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path cache;

    private static DefaultVisuals listing(Map<String, byte[]> files) {
        List<String> lines = new ArrayList<>(List.of("commit\tabc123"));
        files.forEach((path, bytes) -> lines.add(path + "\t" + DefaultVisuals.sha256(bytes) + "\t" + bytes.length));
        return DefaultVisuals.read(lines);
    }

    @Test
    void everyListedFileIsFetchedIntoTheFolderOfItsCommit() throws IOException {
        DefaultVisuals visuals = listing(Map.of("resource_pack/water/water.json", WATER,
            "resource_pack/atmospherics/atmospherics.json", SKY));
        Path folder = visuals.folder(cache);
        List<URI> asked = new CopyOnWriteArrayList<>();

        visuals.fetch(folder, DefaultVisuals.SOURCE, address -> {
            asked.add(address);
            return address.getPath().endsWith("water.json") ? WATER : SKY;
        }, held -> { });

        assertTrue(folder.endsWith(Path.of("default-visuals", "abc123")));
        assertEquals(2, asked.size());
        assertTrue(asked.contains(URI.create(
            "https://raw.githubusercontent.com/Mojang/bedrock-samples/abc123/resource_pack/water/water.json")));
        assertTrue(visuals.missing(folder).isEmpty());
        assertEquals("{\"water\": 1}",
            Files.readString(DefaultVisuals.resourcePack(folder).resolve("water/water.json")));
    }

    @Test
    void aFileWhoseBytesDifferFromTheListIsRefusedAndNotWritten() {
        DefaultVisuals visuals = listing(Map.of("resource_pack/water/water.json", WATER));
        Path folder = visuals.folder(cache);

        assertThrows(IOException.class,
            () -> visuals.fetch(folder, DefaultVisuals.SOURCE, address -> SKY, held -> { }));
        assertFalse(Files.exists(folder.resolve("resource_pack/water/water.json")));
        assertEquals(1, visuals.missing(folder).size());
    }

    @Test
    void aHeldFileIsNotFetchedAgainAndADamagedOneIs() throws IOException {
        DefaultVisuals visuals = listing(Map.of("resource_pack/water/water.json", WATER,
            "resource_pack/atmospherics/atmospherics.json", SKY));
        Path folder = visuals.folder(cache);
        visuals.fetch(folder, DefaultVisuals.SOURCE,
            address -> address.getPath().endsWith("water.json") ? WATER : SKY, held -> { });
        Files.writeString(folder.resolve("resource_pack/atmospherics/atmospherics.json"), "damaged");

        List<URI> asked = new CopyOnWriteArrayList<>();
        visuals.fetch(folder, DefaultVisuals.SOURCE, address -> {
            asked.add(address);
            return SKY;
        }, held -> { });

        assertEquals(1, asked.size());
        assertTrue(asked.getFirst().getPath().endsWith("atmospherics.json"));
        assertTrue(visuals.missing(folder).isEmpty());
    }

    @Test
    void theCommittedListNamesACommitAndAHashPerFile() {
        DefaultVisuals listed = DefaultVisuals.listed();

        assertTrue(listed.commit().matches("[0-9a-f]{40}"), listed.commit());
        assertFalse(listed.files().isEmpty());
        assertTrue(listed.files().stream().allMatch(file -> file.sha256().matches("[0-9a-f]{64}")
            && file.path().startsWith("resource_pack/") && file.size() > 0));
    }
}
