package at.ioexception.mcaddon.pack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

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
}
