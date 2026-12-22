package at.ioexception.mcaddon.pack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An update dropped while the game runs waits in the cache, and the next start puts it in place of
 * the entry it replaces, keeping the old one aside and never overwriting another add-on's file.
 */
class PendingUpdatesTest {
    @TempDir
    Path directory;

    @Test
    void anUpdateTakesThePlaceOfTheEntryItReplaces() throws IOException {
        Path cache = directory.resolve("cache");
        Path addons = Files.createDirectories(directory.resolve("addons"));
        Files.writeString(addons.resolve("Mobs.mcaddon"), "old");
        Path update = Files.writeString(Files.createDirectories(directory.resolve("dropped")).resolve("Mobs.mcaddon"),
            "new");

        PendingUpdates.stage(cache, update, "Mobs.mcaddon");
        assertEquals("old", Files.readString(addons.resolve("Mobs.mcaddon")));

        PendingUpdates.apply(cache, addons);
        assertEquals("new", Files.readString(addons.resolve("Mobs.mcaddon")));
        assertEquals("old", Files.readString(cache.resolve("replaced").resolve("Mobs.mcaddon")));
        assertFalse(Files.exists(cache.resolve("pending").resolve("Mobs.mcaddon")));
    }

    @Test
    void anUpdateNamedLikeAnotherAddOnKeepsThatOne() throws IOException {
        Path cache = directory.resolve("cache");
        Path addons = Files.createDirectories(directory.resolve("addons"));
        Files.writeString(addons.resolve("Mobs v1.mcaddon"), "old");
        Files.writeString(addons.resolve("Mobs.mcaddon"), "another add-on");
        Path update = Files.writeString(Files.createDirectories(directory.resolve("dropped")).resolve("Mobs.mcaddon"),
            "new");

        PendingUpdates.stage(cache, update, "Mobs v1.mcaddon");
        PendingUpdates.apply(cache, addons);

        assertEquals("another add-on", Files.readString(addons.resolve("Mobs.mcaddon")));
        assertEquals("new", Files.readString(addons.resolve("Mobs (2).mcaddon")));
        assertFalse(Files.exists(addons.resolve("Mobs v1.mcaddon")));
    }

    @Test
    void aRemovedAddOnLeavesAtTheNextStartWithItsOlderCopyAndItsWaitingUpdate() throws IOException {
        Path cache = directory.resolve("cache");
        Path addons = Files.createDirectories(directory.resolve("addons"));
        UUID mobs = UUID.randomUUID();
        addon(addons.resolve("Mobs.mcaddon"), mobs);
        addon(addons.resolve("Mobs old.mcaddon"), mobs);
        addon(addons.resolve("Blocks.mcaddon"), UUID.randomUUID());
        Path dropped = Files.createDirectories(directory.resolve("dropped")).resolve("Mobs next.mcaddon");
        addon(dropped, mobs);
        PendingUpdates.stage(cache, dropped, "Mobs.mcaddon");

        PendingUpdates.remove(cache, addons, "Mobs.mcaddon");
        assertTrue(PendingUpdates.removing(cache, "Mobs.mcaddon"));
        assertTrue(Files.exists(addons.resolve("Mobs.mcaddon")), "The running game still reads the entry.");

        PendingUpdates.applyRemovals(cache, addons);
        PendingUpdates.apply(cache, addons);
        assertFalse(Files.exists(addons.resolve("Mobs.mcaddon")));
        assertFalse(Files.exists(addons.resolve("Mobs old.mcaddon")));
        assertFalse(Files.exists(addons.resolve("Mobs next.mcaddon")));
        assertTrue(Files.exists(addons.resolve("Blocks.mcaddon")));
        assertTrue(Files.exists(cache.resolve("replaced").resolve("Mobs.mcaddon")));
        assertFalse(PendingUpdates.removing(cache, "Mobs.mcaddon"));
    }

    private static void addon(Path archive, UUID uuid) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(archive))) {
            out.putNextEntry(new ZipEntry("manifest.json"));
            out.write("""
                {"format_version": 2, "header": {"name": "Pack", "uuid": "%s", "version": [1, 0, 0]},
                 "modules": [{"type": "data", "uuid": "%s", "version": [1, 0, 0]}]}
                """.formatted(uuid, UUID.randomUUID()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.closeEntry();
        }
    }
}
