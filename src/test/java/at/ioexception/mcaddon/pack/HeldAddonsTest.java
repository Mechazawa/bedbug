package at.ioexception.mcaddon.pack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A dropped add-on is compared with what `addons/` holds and with the updates waiting to go there:
 * the files themselves, so a copy installed during this run counts, and an update must hold every
 * pack of each entry it takes the place of.
 */
class HeldAddonsTest {
    private static final UUID RESOURCES = UUID.randomUUID();
    private static final UUID BEHAVIOUR = UUID.randomUUID();

    @TempDir
    Path directory;

    private Path addons() throws IOException {
        return Files.createDirectories(directory.resolve("addons"));
    }

    private Path cache() {
        return directory.resolve("cache");
    }

    private Path dropped(String name) throws IOException {
        return Files.createDirectories(directory.resolve("dropped")).resolve(name);
    }

    private HeldAddons.Match match(Path source, Set<UUID> alongside) throws IOException {
        return HeldAddons.read(addons(), cache()).match(source, versions(source), alongside);
    }

    @Test
    void aPackUpdatingPartOfAnEntryIsRefusedUnlessTheRestComesWithIt() throws IOException {
        archive(addons().resolve("Mobs.mcaddon"), pack("resources", RESOURCES, "1.0.0"),
            pack("data", BEHAVIOUR, "1.0.0"));
        Path half = archive(dropped("Mobs RP.mcpack"), pack("resources", RESOURCES, "1.1.0"));

        HeldAddons.Match alone = match(half, Set.of(RESOURCES));
        assertEquals(HeldAddons.Kind.PARTIAL, alone.kind());
        assertEquals(List.of("Mobs.mcaddon"), alone.replaces());
        HeldAddons.Match together = match(half, Set.of(RESOURCES, BEHAVIOUR));
        assertEquals(HeldAddons.Kind.UPDATE, together.kind());
        assertEquals(List.of("Mobs.mcaddon"), together.replaces());
    }

    @Test
    void aPackTakingTheWaitingUpdatesPlaceMustHoldAllOfIt() throws IOException {
        archive(addons().resolve("A.mcpack"), pack("resources", RESOURCES, "1.0.0"));
        archive(addons().resolve("B.mcpack"), pack("data", BEHAVIOUR, "1.0.0"));
        stage(cache(), archive(dropped("All.mcaddon"), pack("resources", RESOURCES, "2.0.0"),
            pack("data", BEHAVIOUR, "2.0.0")), List.of("A.mcpack", "B.mcpack"));
        Path part = archive(dropped("Part.mcpack"), pack("resources", RESOURCES, "3.0.0"));

        assertEquals(HeldAddons.Kind.PARTIAL, match(part, Set.of(RESOURCES)).kind());
        assertEquals(HeldAddons.Kind.UPDATE, match(part, Set.of(RESOURCES, BEHAVIOUR)).kind());
    }

    @Test
    void anAddOnHeldInTwoFilesIsUpdatedInBoth() throws IOException {
        archive(addons().resolve("Mobs BP.mcpack"), pack("data", BEHAVIOUR, "1.0.0"));
        archive(addons().resolve("Mobs RP.mcpack"), pack("resources", RESOURCES, "1.0.0"));
        Path whole = archive(dropped("Mobs.mcaddon"), pack("resources", RESOURCES, "1.1.0"),
            pack("data", BEHAVIOUR, "1.1.0"));

        HeldAddons.Match match = match(whole, Set.of(RESOURCES, BEHAVIOUR));
        assertEquals(HeldAddons.Kind.UPDATE, match.kind());
        assertEquals(List.of("Mobs BP.mcpack", "Mobs RP.mcpack"), match.replaces());
        assertEquals("1.1.0", match.to().toString());
    }

    @Test
    void aCopyLyingInTheAddonsFolderIsInstalledAlready() throws IOException {
        Path installed = archive(addons().resolve("Hermit.mcaddon"), pack("data", BEHAVIOUR, "1.0.0"));
        Path again = Files.copy(installed, dropped("Hermit.mcaddon"));

        assertEquals(HeldAddons.Kind.INSTALLED, match(again, Set.of(BEHAVIOUR)).kind());
    }

    @Test
    void aFolderHoldingTheSameFilesIsInstalledAlready() throws IOException {
        String manifest = pack("data", BEHAVIOUR, "1.0.0");
        Path installed = Files.createDirectories(addons().resolve("Hermit").resolve("BP"));
        Files.writeString(installed.resolve("manifest.json"), manifest);
        Path again = Files.createDirectories(dropped("Hermit").resolve("BP"));
        Files.writeString(again.resolve("manifest.json"), manifest);

        assertEquals(HeldAddons.Kind.INSTALLED, match(again.getParent(), Set.of(BEHAVIOUR)).kind());
    }

    @Test
    void anOlderCopyIsRefusedAgainstTheInstalledOneAndTheOneWaiting() throws IOException {
        archive(addons().resolve("Mobs.mcaddon"), pack("data", BEHAVIOUR, "1.0.0"));
        Path older = archive(dropped("Mobs 0.9.mcaddon"), pack("data", BEHAVIOUR, "0.9.0"));
        assertEquals(HeldAddons.Kind.OLDER, match(older, Set.of(BEHAVIOUR)).kind());

        stage(cache(), archive(dropped("Mobs 1.2.mcaddon"), pack("data", BEHAVIOUR, "1.2.0")),
            List.of("Mobs.mcaddon"));
        Path between = archive(dropped("Mobs 1.1.mcaddon"), pack("data", BEHAVIOUR, "1.1.0"));
        HeldAddons.Match waiting = match(between, Set.of(BEHAVIOUR));
        assertEquals(HeldAddons.Kind.WAITING, waiting.kind());
        assertEquals("1.2.0", waiting.from().toString());
        Path newer = archive(dropped("Mobs 1.3.mcaddon"), pack("data", BEHAVIOUR, "1.3.0"));
        assertEquals(HeldAddons.Kind.UPDATE, match(newer, Set.of(BEHAVIOUR)).kind());
    }

    @Test
    void anEntryQueuedForRemovalDoesNotCount() throws IOException {
        Path installed = archive(addons().resolve("Hermit.mcaddon"), pack("data", BEHAVIOUR, "1.0.0"));
        PendingUpdates.remove(cache(), addons(), "Hermit.mcaddon");

        assertEquals(HeldAddons.Kind.NEW, match(Files.copy(installed, dropped("Hermit.mcaddon")),
            Set.of(BEHAVIOUR)).kind());
    }

    private static Map<UUID, SemVer> versions(Path source) {
        Map<UUID, SemVer> versions = new LinkedHashMap<>();
        BundledAddons.manifests(source).forEach(manifest -> versions.put(manifest.uuid(), manifest.version()));
        return versions;
    }

    private static String pack(String type, UUID uuid, String version) {
        return """
            {"format_version": 2, "header": {"name": "Pack", "uuid": "%s", "version": "%s"},
             "modules": [{"type": "%s", "uuid": "%s", "version": "%s"}]}
            """.formatted(uuid, version, type, UUID.randomUUID(), version);
    }

    private static Path archive(Path archive, String... manifests) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (int i = 0; i < manifests.length; i++) {
                out.putNextEntry(new ZipEntry("pack" + i + "/manifest.json"));
                out.write(manifests[i].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return archive;
    }

    private static void stage(Path cache, Path source, List<String> replaces) throws IOException {
        PendingUpdates.stage(cache, List.of(new PendingUpdates.Update(source, replaces)));
    }
}
