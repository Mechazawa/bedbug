package at.ioexception.mcaddon.pack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

        PendingUpdates.stage(cache, update, List.of("Mobs.mcaddon"));
        assertEquals("old", Files.readString(addons.resolve("Mobs.mcaddon")));

        PendingUpdates.apply(cache, addons);
        assertEquals("new", Files.readString(addons.resolve("Mobs.mcaddon")));
        assertEquals("old", Files.readString(cache.resolve("replaced").resolve("Mobs.mcaddon")));
        assertTrue(PendingUpdates.waiting(cache).isEmpty());
    }

    @Test
    void twoUpdatesOfOneFileNameBothGoIn() throws IOException {
        Path cache = directory.resolve("cache");
        Path addons = Files.createDirectories(directory.resolve("addons"));
        UUID mobs = UUID.randomUUID();
        UUID blocks = UUID.randomUUID();
        addon(addons.resolve("Mobs.mcaddon"), mobs);
        addon(addons.resolve("Blocks.mcaddon"), blocks);
        Path first = addon(Files.createDirectories(directory.resolve("a")).resolve("addon.mcaddon"), mobs);
        Path second = addon(Files.createDirectories(directory.resolve("b")).resolve("addon.mcaddon"), blocks);

        PendingUpdates.stage(cache, first, List.of("Mobs.mcaddon"));
        PendingUpdates.stage(cache, second, List.of("Blocks.mcaddon"));
        PendingUpdates.apply(cache, addons);

        assertEquals(List.of("addon (2).mcaddon", "addon.mcaddon"), names(addons));
        assertEquals(Set.of(mobs, blocks), Set.of(uuidIn(addons.resolve("addon.mcaddon")),
            uuidIn(addons.resolve("addon (2).mcaddon"))));
    }

    @Test
    void aLaterUpdateOfOneAddOnTakesThePlaceOfTheOneWaiting() throws IOException {
        Path cache = directory.resolve("cache");
        Path addons = Files.createDirectories(directory.resolve("addons"));
        UUID mobs = UUID.randomUUID();
        addon(addons.resolve("Mobs 1.0.mcaddon"), mobs);
        Path dropped = Files.createDirectories(directory.resolve("dropped"));

        PendingUpdates.stage(cache, addon(dropped.resolve("Mobs 1.1.mcaddon"), mobs), List.of("Mobs 1.0.mcaddon"));
        PendingUpdates.stage(cache, addon(dropped.resolve("Mobs 1.2.mcaddon"), mobs), List.of("Mobs 1.0.mcaddon"));
        assertEquals(1, PendingUpdates.waiting(cache).size());
        PendingUpdates.apply(cache, addons);

        assertEquals(List.of("Mobs 1.2.mcaddon"), names(addons));
    }

    @Test
    void anUpdateHoldingWhatTwoFilesHeldReplacesBoth() throws IOException {
        Path cache = directory.resolve("cache");
        Path addons = Files.createDirectories(directory.resolve("addons"));
        UUID resources = UUID.randomUUID();
        UUID behaviour = UUID.randomUUID();
        archive(addons.resolve("Mobs RP.mcpack"), manifest("resources", resources));
        archive(addons.resolve("Mobs BP.mcpack"), manifest("data", behaviour));
        Path update = Files.createDirectories(directory.resolve("dropped")).resolve("Mobs.mcaddon");
        archive(update, manifest("resources", resources), manifest("data", behaviour));

        PendingUpdates.stage(cache, update, List.of("Mobs BP.mcpack", "Mobs RP.mcpack"));
        PendingUpdates.apply(cache, addons);

        assertEquals(List.of("Mobs.mcaddon"), names(addons));
    }

    @Test
    void anUpdateFailingToCopyLeavesTheOneWaiting() throws IOException {
        Path cache = directory.resolve("cache");
        UUID mobs = UUID.randomUUID();
        Path dropped = Files.createDirectories(directory.resolve("dropped"));
        PendingUpdates.stage(cache, addon(dropped.resolve("Mobs 1.1.mcaddon"), mobs), List.of("Mobs.mcaddon"));
        Path broken = Files.createDirectories(dropped.resolve("Mobs 1.2"));
        Files.writeString(broken.resolve("manifest.json"), manifest("data", mobs));
        Files.createSymbolicLink(broken.resolve("gone.png"), broken.resolve("nowhere.png"));

        assertThrows(IOException.class, () -> PendingUpdates.stage(cache, broken, List.of("Mobs.mcaddon")));
        assertEquals(List.of("Mobs 1.1.mcaddon"), PendingUpdates.waiting(cache).stream()
            .map(update -> update.entry().getFileName().toString()).toList());
    }

    @Test
    void anUpdateTakingTheWaitingOnesPlaceReplacesItsEntriesToo() throws IOException {
        Path cache = directory.resolve("cache");
        Path addons = Files.createDirectories(directory.resolve("addons"));
        UUID mobs = UUID.randomUUID();
        addon(addons.resolve("Mobs.mcaddon"), mobs);
        addon(addons.resolve("Mobs copy.mcaddon"), mobs);
        Path dropped = Files.createDirectories(directory.resolve("dropped"));

        PendingUpdates.stage(cache, addon(dropped.resolve("Mobs 1.1.mcaddon"), mobs),
            List.of("Mobs.mcaddon", "Mobs copy.mcaddon"));
        PendingUpdates.stage(cache, addon(dropped.resolve("Mobs 1.2.mcaddon"), mobs), List.of("Mobs.mcaddon"));
        PendingUpdates.apply(cache, addons);

        assertEquals(List.of("Mobs 1.2.mcaddon"), names(addons));
    }

    @Test
    void anEntryAnEarlierUpdatePutInPlaceStays() throws IOException {
        Path cache = directory.resolve("cache");
        Path addons = Files.createDirectories(directory.resolve("addons"));
        UUID left = UUID.randomUUID();
        UUID right = UUID.randomUUID();
        addon(addons.resolve("Left.mcaddon"), left);
        addon(addons.resolve("Right.mcaddon"), right);
        Path dropped = Files.createDirectories(directory.resolve("dropped"));

        PendingUpdates.stage(cache, addon(dropped.resolve("Left.mcaddon"), right),
            List.of("Left.mcaddon", "Right.mcaddon"));
        PendingUpdates.stage(cache, addon(dropped.resolve("Other.mcaddon"), left), List.of("Left.mcaddon"));
        PendingUpdates.apply(cache, addons);

        assertEquals(List.of("Left.mcaddon", "Other.mcaddon"), names(addons));
        assertEquals(right, uuidIn(addons.resolve("Left.mcaddon")));
    }

    @Test
    void anOlderNoteNamesOneEntryWhateverItHolds() throws IOException {
        Path cache = directory.resolve("cache");
        Path pending = Files.createDirectories(cache.resolve("pending"));
        Files.writeString(pending.resolve("Mobs.mcaddon"), "new");
        Files.writeString(pending.resolve("Mobs.mcaddon.replaces"), "First\nSecond.mcaddon");

        assertEquals(List.of("First\nSecond.mcaddon"), PendingUpdates.waiting(cache).get(0).replaces());
    }

    @Test
    void anUpdateLyingBesideItsNoteGoesIn() throws IOException {
        Path cache = directory.resolve("cache");
        Path addons = Files.createDirectories(directory.resolve("addons"));
        Files.writeString(addons.resolve("Mobs.mcaddon"), "old");
        Path pending = Files.createDirectories(cache.resolve("pending"));
        Files.writeString(pending.resolve("Mobs next.mcaddon"), "new");
        Files.writeString(pending.resolve("Mobs next.mcaddon.replaces"), "Mobs.mcaddon");

        PendingUpdates.apply(cache, addons);

        assertEquals(List.of("Mobs next.mcaddon"), names(addons));
        assertEquals("new", Files.readString(addons.resolve("Mobs next.mcaddon")));
        assertTrue(PendingUpdates.waiting(cache).isEmpty());
    }

    @Test
    void anUpdateNamedLikeAnotherAddOnKeepsThatOne() throws IOException {
        Path cache = directory.resolve("cache");
        Path addons = Files.createDirectories(directory.resolve("addons"));
        Files.writeString(addons.resolve("Mobs v1.mcaddon"), "old");
        Files.writeString(addons.resolve("Mobs.mcaddon"), "another add-on");
        Path update = Files.writeString(Files.createDirectories(directory.resolve("dropped")).resolve("Mobs.mcaddon"),
            "new");

        PendingUpdates.stage(cache, update, List.of("Mobs v1.mcaddon"));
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
        PendingUpdates.stage(cache, dropped, List.of("Mobs.mcaddon"));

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

    @Test
    void theOtherHalfInAFileOfItsOwnGoesTooUnlessSomethingElseNeedsIt() throws IOException {
        Path addons = Files.createDirectories(directory.resolve("addons"));
        UUID resources = UUID.randomUUID();
        UUID shared = UUID.randomUUID();
        archive(addons.resolve("Mobs RP.mcpack"), manifest("resources", resources));
        archive(addons.resolve("Mobs BP.mcpack"), manifest("data", UUID.randomUUID(), resources, shared));
        archive(addons.resolve("Library RP.mcpack"), manifest("resources", shared));
        archive(addons.resolve("Blocks BP.mcpack"), manifest("data", UUID.randomUUID(), shared));

        assertEquals(Set.of("Mobs BP.mcpack", "Mobs RP.mcpack"), PendingUpdates.removal(addons, "Mobs BP.mcpack"));
        assertEquals(Set.of("Mobs BP.mcpack", "Mobs RP.mcpack"), PendingUpdates.removal(addons, "Mobs RP.mcpack"));
    }

    @Test
    void aFileHoldingTwoAddOnsTakesBothAndTheirOtherCopies() throws IOException {
        Path addons = Files.createDirectories(directory.resolve("addons"));
        UUID mobs = UUID.randomUUID();
        UUID blocks = UUID.randomUUID();
        archive(addons.resolve("Both.mcaddon"), manifest("data", mobs), manifest("data", blocks));
        archive(addons.resolve("Blocks old.mcaddon"), manifest("data", blocks));
        archive(addons.resolve("Other.mcaddon"), manifest("data", UUID.randomUUID()));

        assertEquals(Set.of("Both.mcaddon", "Blocks old.mcaddon"), PendingUpdates.removal(addons, "Both.mcaddon"));
    }

    private static Path addon(Path archive, UUID uuid) throws IOException {
        archive(archive, manifest("data", uuid));
        return archive;
    }

    private static UUID uuidIn(Path entry) {
        return BundledAddons.manifests(entry).get(0).uuid();
    }

    private static List<String> names(Path folder) throws IOException {
        try (var entries = Files.list(folder)) {
            return entries.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    private static String manifest(String type, UUID uuid, UUID... needed) {
        String dependencies = Arrays.stream(needed)
            .map(one -> "{\"uuid\": \"%s\", \"version\": [1, 0, 0]}".formatted(one))
            .collect(Collectors.joining(", "));
        return """
            {"format_version": 2, "header": {"name": "Pack", "uuid": "%s", "version": [1, 0, 0]},
             "modules": [{"type": "%s", "uuid": "%s", "version": [1, 0, 0]}], "dependencies": [%s]}
            """.formatted(uuid, type, UUID.randomUUID(), dependencies);
    }

    private static void archive(Path archive, String... manifests) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (int i = 0; i < manifests.length; i++) {
                out.putNextEntry(new ZipEntry("pack" + i + "/manifest.json"));
                out.write(manifests[i].getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
    }
}
