package at.ioexception.mcaddon.pack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The add-ons the jar carries go into `addons/` on the first start, stay out once the player deleted
 * them, and are replaced when a later jar carries other bytes of the same or a higher version. Each
 * reconcile here is one start of the game.
 */
class BundledAddonsTest {
    private static final UUID SHOWCASE = UUID.fromString("5c0e0b1a-1111-4a2b-9c3d-000000000001");
    private static final String NAME = "bedbug-showcase.mcaddon";

    @TempDir
    Path directory;

    private Path addons() {
        return directory.resolve("addons");
    }

    private Path cache() {
        return directory.resolve(".mcaddon");
    }

    private Path record() {
        return directory.resolve("config").resolve("mcaddon-bundled.json");
    }

    /** One start: what the jar carries, then the updates put in place before `addons/` is read. */
    private void start(BundledAddons.Carried carried) {
        BundledAddons.reconcile(List.of(carried), addons(), cache(), record());
        PendingUpdates.apply(cache(), addons());
    }

    @Test
    void theFirstStartInstallsTheAddOn() throws IOException {
        BundledAddons.Carried carried = carried("1.0.0", "first");
        start(carried);
        assertArrayEquals(Files.readAllBytes(carried.file()), Files.readAllBytes(addons().resolve(NAME)));
        assertTrue(Files.readString(record()).contains(carried.sha256()));
    }

    @Test
    void anAddOnThePlayerDeletedStaysDeleted() throws IOException {
        start(carried("1.0.0", "first"));
        Files.delete(addons().resolve(NAME));
        start(carried("1.0.0", "first"));
        start(carried("1.1.0", "newer"));
        assertFalse(Files.exists(addons().resolve(NAME)));
        Path pending = cache().resolve("pending");
        assertTrue(!Files.exists(pending) || names(pending).isEmpty());
    }

    @Test
    void aNewerCarriedCopyReplacesTheInstalledOne() throws IOException {
        start(carried("1.0.0", "first"));
        BundledAddons.Carried newer = carried("1.1.0", "newer");
        start(newer);
        assertArrayEquals(Files.readAllBytes(newer.file()), Files.readAllBytes(addons().resolve(NAME)));
        assertTrue(Files.readString(record()).contains(newer.sha256()));
        assertEquals(List.of(NAME), names(addons()));
    }

    @Test
    void otherBytesOfTheSameVersionReplaceTheInstalledCopy() throws IOException {
        start(carried("1.0.0", "first"));
        BundledAddons.Carried rebuilt = carried("1.0.0", "rebuilt");
        start(rebuilt);
        assertArrayEquals(Files.readAllBytes(rebuilt.file()), Files.readAllBytes(addons().resolve(NAME)));
    }

    @Test
    void anOlderCarriedCopyLeavesTheInstalledOneAlone() throws IOException {
        BundledAddons.Carried newer = carried("1.1.0", "newer");
        start(newer);
        start(carried("1.0.0", "older"));
        assertArrayEquals(Files.readAllBytes(newer.file()), Files.readAllBytes(addons().resolve(NAME)));
    }

    @Test
    void aCopyThePlayerInstalledIsTakenAndNotCopiedAgain() throws IOException {
        Path own = archive(Files.createDirectories(addons()).resolve("Bedbug Showcase.mcaddon"), "1.0.0", "first");
        BundledAddons.Carried carried = carried("1.0.0", "first");
        start(carried);
        assertEquals(List.of("Bedbug Showcase.mcaddon"), names(addons()));
        assertTrue(Files.readString(record()).contains("Bedbug Showcase.mcaddon"));
        assertArrayEquals(Files.readAllBytes(carried.file()), Files.readAllBytes(own));
    }

    private BundledAddons.Carried carried(String version, String content) throws IOException {
        Path jar = Files.createDirectories(directory.resolve("jar-" + content));
        return BundledAddons.Carried.read(archive(jar.resolve(NAME), version, content));
    }

    private static List<String> names(Path folder) throws IOException {
        try (var entries = Files.list(folder)) {
            return entries.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    /** An add-on of one resource pack whose header is `SHOWCASE` at `version`, carrying `content`. */
    private static Path archive(Path file, String version, String content) throws IOException {
        String manifest = """
            {"format_version": 2,
             "header": {"name": "Bedbug Showcase", "uuid": "%s", "version": "%s", "min_engine_version": [1, 21, 0]},
             "modules": [{"type": "resources", "uuid": "%s", "version": "%s"}]}
            """.formatted(SHOWCASE, version, UUID.nameUUIDFromBytes(version.getBytes(StandardCharsets.UTF_8)),
            version);
        try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("Bedbug Showcase RP/manifest.json"));
            zip.write(manifest.getBytes(StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry("Bedbug Showcase RP/content.txt"));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }
}
