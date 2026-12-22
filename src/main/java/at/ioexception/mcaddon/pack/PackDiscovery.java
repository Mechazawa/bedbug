package at.ioexception.mcaddon.pack;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.util.Json;

import at.ioexception.mcaddon.util.LangText;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** Finds the packs in `<instance>/addons/` and reads their manifests. */
public final class PackDiscovery {
    /** A pack can sit a few directories down inside an archive; it never sits deeper than this. */
    private static final int MANIFEST_SEARCH_DEPTH = 5;

    private PackDiscovery() {
    }

    public static PackSet scan() {
        Path addons = McAddonPaths.addons();
        // Before the carried add-ons, so one the player removed is not updated back into `addons/`.
        PendingUpdates.applyRemovals(McAddonPaths.cache(), addons);
        BundledAddons.install(addons, McAddonPaths.cache());
        PendingUpdates.apply(McAddonPaths.cache(), addons);
        List<BedrockPack> packs = new ArrayList<>();
        List<LangText> problems = new ArrayList<>();

        try {
            Files.createDirectories(addons);
        } catch (IOException error) {
            problems.add(LangText.of("mcaddon.pack.problem.create_folder", addons, error.getMessage()));
            return PackOrder.sort(packs, problems);
        }

        List<Path> entries = sortedEntries(addons, problems);
        // A listing that failed says nothing about what is installed, so nothing is dropped on it.
        if (entries == null) return PackOrder.sort(packs, problems);

        Set<String> unpacked = new HashSet<>(ReceivedArchives.inCache().held());
        for (Path entry : entries) {
            List<BedrockPack> read = read(entry, entry.getFileName().toString(), problems);
            read.stream().map(BedrockPack::archive).filter(java.util.Objects::nonNull).forEach(unpacked::add);
            packs.addAll(read);
        }
        Archives.forgetUnused(McAddonPaths.cache(), unpacked);

        return PackOrder.sort(newestCopies(packs, problems), problems);
    }

    /** Null where the directory could not be listed, which is not the same as holding no packs. */
    private static List<Path> sortedEntries(Path addons, List<LangText> problems) {
        try (Stream<Path> entries = Files.list(addons)) {
            return entries.sorted().toList();
        } catch (IOException error) {
            problems.add(LangText.of("mcaddon.pack.problem.list_folder", addons, error.getMessage()));
            return null;
        }
    }

    /**
     * The packs one entry of `addons/` holds, a folder or an archive, reported under `origin`, or none
     * for a file of any other kind.
     */
    public static List<BedrockPack> read(Path entry, String origin, List<LangText> problems) {
        List<BedrockPack> packs = new ArrayList<>();
        String name = origin.toLowerCase(java.util.Locale.ROOT);
        try {
            if (Files.isDirectory(entry)) {
                collect(entry, origin, null, packs, problems);
            } else if (Archives.isArchive(entry)) {
                packs.addAll(readArchive(entry, Archives.sha256(entry), origin, problems));
            } else if (name.endsWith(".mcworld")) {
                problems.add(LangText.of("mcaddon.pack.problem.world", origin));
            } else if (name.endsWith(".mctemplate")) {
                problems.add(LangText.of("mcaddon.pack.problem.world_template", origin));
            }
        } catch (IOException | RuntimeException unreadable) {
            McAddon.LOGGER.warn("Could not read {}: {}", origin, unreadable.toString());
            problems.add(notAnAddOn(origin));
        }
        return packs;
    }

    private static LangText notAnAddOn(String origin) {
        return LangText.of("mcaddon.pack.problem.invalid", origin);
    }

    /**
     * Each add-on once. Where two entries carry a pack of one header uuid, the higher version is
     * read and the other entry is named as a copy that is ignored; of two copies of one version, the
     * first by name is read.
     */
    static List<BedrockPack> newestCopies(List<BedrockPack> packs, List<LangText> problems) {
        java.util.Map<java.util.UUID, BedrockPack> newest = new java.util.HashMap<>();
        packs.forEach(pack -> newest.merge(pack.manifest().uuid(), pack,
            (held, other) -> other.manifest().version().compareTo(held.manifest().version()) > 0 ? other : held));
        java.util.Map<String, BedrockPack> ignored = new java.util.LinkedHashMap<>();
        packs.stream().filter(pack -> !newest.get(pack.manifest().uuid()).origin().equals(pack.origin()))
            .forEach(pack -> ignored.putIfAbsent(pack.origin(), pack));
        ignored.forEach((origin, pack) -> {
            BedrockPack kept = newest.get(pack.manifest().uuid());
            problems.add(pack.manifest().version().equals(kept.manifest().version())
                ? LangText.of("mcaddon.pack.problem.second_copy", origin, pack.displayName(),
                    pack.manifest().version(), kept.origin())
                : LangText.of("mcaddon.pack.problem.older_copy", origin, pack.displayName(),
                    pack.manifest().version(), kept.origin(), kept.manifest().version()));
            McAddon.LOGGER.warn("Ignored {}, a copy of {} beside {}.", origin, pack.displayName(), kept.origin());
        });
        return packs.stream().filter(pack -> !ignored.containsKey(pack.origin())).toList();
    }

    /**
     * The packs inside one archive, unpacked into the cache under its digest.
     *
     * @param origin the name the archive is reported under
     */
    public static List<BedrockPack> readArchive(Path archive, String sha256, String origin, List<LangText> problems)
        throws IOException {
        List<BedrockPack> packs = new ArrayList<>();
        collect(Archives.extract(archive, sha256, McAddonPaths.cache()), origin, sha256, packs, problems);
        return packs;
    }

    private static void collect(Path root, String origin, String archive, List<BedrockPack> packs,
        List<LangText> problems) throws IOException {
        List<Path> manifests;
        try (Stream<Path> walk = Files.walk(root, MANIFEST_SEARCH_DEPTH)) {
            manifests = walk.filter(path -> path.getFileName().toString().equals("manifest.json"))
                .sorted()
                .toList();
        }

        if (manifests.isEmpty()) {
            problems.add(archive == null
                ? LangText.of("mcaddon.pack.problem.no_manifest", origin)
                : notAnAddOn(origin));
            return;
        }

        for (Path manifestFile : manifests) {
            PackManifest manifest = readManifest(manifestFile, origin, problems);
            if (manifest == null) continue;

            BedrockPack pack = new BedrockPack(manifestFile.getParent(), manifest, origin, archive);
            if (pack.role() == PackRole.OTHER) {
                problems.add(manifest.has(PackManifest.ModuleType.WORLD_TEMPLATE)
                    ? LangText.of("mcaddon.pack.problem.world_template", origin)
                    : LangText.of("mcaddon.pack.problem.other_role", origin, pack.displayName()));
                continue;
            }
            packs.add(pack);
        }
    }

    private static PackManifest readManifest(Path file, String origin, List<LangText> problems) {
        try {
            PackManifest manifest = PackManifest.tryFrom(Json.parseObject(file));
            if (manifest == null) problems.add(LangText.of("mcaddon.pack.problem.no_uuid", origin));
            return manifest;
        } catch (IOException | RuntimeException error) {
            McAddon.LOGGER.warn("Could not read the manifest of {}: {}", origin, error.toString());
            problems.add(LangText.of("mcaddon.pack.problem.bad_json", origin));
            return null;
        }
    }
}
