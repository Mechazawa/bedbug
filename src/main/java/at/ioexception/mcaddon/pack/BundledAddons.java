package at.ioexception.mcaddon.pack;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/**
 * The add-ons the mod jar carries: the Bedbug Showcase and the Vibrant Visuals Tour.
 *
 * The first start copies each into `addons/`, and `config/mcaddon-bundled.json` records the entry it
 * went to, with its digest and version. The record is kept outside `.mcaddon/`, which may be deleted
 * at any time. An entry the record names that is gone from `addons/` was deleted by the player and
 * is never put back. A jar carrying other bytes at the same or a higher version replaces the entry
 * the way a dropped update does: staged in `.mcaddon/pending/` and swapped before `addons/` is read.
 *
 * A carried add-on is off in new worlds. That is a property of the add-on, known from the jar, so it
 * holds whether the mod or the player put the file in `addons/`.
 */
public final class BundledAddons {
    private static final String RESOURCES = "/mcaddon/bundled/";
    private static final Gson GSON = new Gson();

    private static volatile Set<UUID> carried = Set.of();

    private BundledAddons() {
    }

    /** One archive the jar carries, copied out of it into the cache, with the header uuids of its packs. */
    record Carried(String name, Path file, String sha256, SemVer version, Set<UUID> uuids) {
        static Carried read(Path file) throws IOException {
            List<PackManifest> manifests = manifests(file);
            return new Carried(file.getFileName().toString(), file, Archives.sha256(file), newest(manifests),
                manifests.stream().map(PackManifest::uuid).collect(Collectors.toUnmodifiableSet()));
        }
    }

    /** The entry of `addons/` a carried archive was installed as. */
    record Installed(String file, String sha256, SemVer version) {
    }

    /** Whether the jar carries the add-on holding a pack of this header uuid, which new worlds leave off. */
    public static boolean carries(UUID uuid) {
        return carried.contains(uuid);
    }

    /** Takes `uuid` for a carried add-on, for a test that needs one without the jar's archives. */
    public static void markForTest(UUID uuid) {
        Set<UUID> marked = new HashSet<>(carried);
        marked.add(uuid);
        carried = Set.copyOf(marked);
    }

    /**
     * Reads what the jar carries, and installs or updates it in `addons/`. A development run installs
     * nothing unless the `mcaddon.bundled` property asks for it, so the harness keeps the add-ons it
     * put in place itself.
     */
    public static void install(Path addons, Path cache) {
        List<Carried> archives = fromJar(cache.resolve("bundled"));
        carried = archives.stream().flatMap(one -> one.uuids().stream()).collect(Collectors.toUnmodifiableSet());
        if (FabricLoader.getInstance().isDevelopmentEnvironment() && !Boolean.getBoolean("mcaddon.bundled")) return;
        reconcile(archives, addons, cache, FabricLoader.getInstance().getConfigDir().resolve("mcaddon-bundled.json"));
    }

    /** The archives `index.txt` lists, each copied to `directory`; none where the jar carries no index. */
    private static List<Carried> fromJar(Path directory) {
        try (InputStream index = BundledAddons.class.getResourceAsStream(RESOURCES + "index.txt")) {
            if (index == null) return List.of();
            List<Carried> archives = new ArrayList<>();
            Files.createDirectories(directory);
            for (String name : new String(index.readAllBytes(), StandardCharsets.UTF_8).lines()
                .filter(line -> !line.isBlank()).toList()) {
                Path file = directory.resolve(name);
                try (InputStream archive = BundledAddons.class.getResourceAsStream(RESOURCES + name)) {
                    Files.copy(Objects.requireNonNull(archive, name), file,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                archives.add(Carried.read(file));
            }
            return archives;
        } catch (IOException | RuntimeException failure) {
            McAddon.LOGGER.error("Could not read the add-ons Bedbug carries.", failure);
            return List.of();
        }
    }

    /**
     * Brings `addons/` in line with `archives` and with the record in `recordFile`: an archive the
     * record does not name is installed, or taken as the entry already holding its add-on, and one
     * whose entry is still there is updated when the jar's copy differs and is not older.
     *
     * The record says what the mod put in `addons/`. An entry whose bytes differ from it, or another
     * entry holding the add-on where the recorded one is gone, is the player's own copy, which only a
     * higher version replaces. With no entry holding the add-on at all, the player deleted it.
     */
    static void reconcile(List<Carried> archives, Path addons, Path cache, Path recordFile) {
        Map<String, Installed> record = read(recordFile);
        Map<String, Installed> before = Map.copyOf(record);
        Map<Path, Set<UUID>> present = new LinkedHashMap<>();
        for (Carried archive : archives) {
            try {
                Installed recorded = record.get(archive.name());
                Installed installed;
                boolean players;
                if (recorded == null || !Files.exists(addons.resolve(recorded.file()))) {
                    if (present.isEmpty()) present.putAll(headers(addons));
                    Optional<Installed> held = adopted(archive, present);
                    if (held.isEmpty()) {
                        if (recorded == null) record.put(archive.name(), copied(archive, addons));
                        continue;
                    }
                    installed = held.get();
                    players = recorded != null;
                } else {
                    Path file = addons.resolve(recorded.file());
                    String sha256 = Files.isDirectory(file) ? "" : Archives.sha256(file);
                    players = !sha256.equals(recorded.sha256());
                    installed = players ? new Installed(recorded.file(), sha256, newest(manifests(file))) : recorded;
                }
                if (replaces(archive, installed, players) && !held(archive, addons.resolve(installed.file()), cache)) {
                    record.put(archive.name(), staged(archive, installed, cache));
                } else {
                    // The record keeps what the mod put there, so a player's copy is told apart again next start.
                    record.put(archive.name(), players
                        ? new Installed(installed.file(), recorded.sha256(), recorded.version()) : installed);
                }
            } catch (IOException failure) {
                McAddon.LOGGER.error("Could not install {}.", archive.name(), failure);
            }
        }
        if (!record.equals(before)) write(recordFile, record);
    }

    /** The entry of `addons/` already holding the archive's add-on, put there by the player. */
    private static Optional<Installed> adopted(Carried archive, Map<Path, Set<UUID>> present) throws IOException {
        Optional<Path> entry = present.entrySet().stream()
            .filter(one -> one.getValue().stream().anyMatch(archive.uuids()::contains))
            .map(Map.Entry::getKey)
            .findFirst();
        if (entry.isEmpty()) return Optional.empty();
        Path file = entry.get();
        String sha256 = Files.isDirectory(file) ? "" : Archives.sha256(file);
        return Optional.of(new Installed(file.getFileName().toString(), sha256, newest(manifests(file))));
    }

    private static Installed copied(Carried archive, Path addons) throws IOException {
        Files.createDirectories(addons);
        Path target = McAddonPaths.free(addons, archive.name(), Set.of());
        Files.copy(archive.file(), target);
        McAddon.LOGGER.info("Installed {}, which comes with Bedbug.", target.getFileName());
        return new Installed(target.getFileName().toString(), archive.sha256(), archive.version());
    }

    /**
     * Whether the jar's copy replaces the entry: where it differs and is not older, or is newer where
     * the entry is the player's own copy.
     */
    private static boolean replaces(Carried archive, Installed installed, boolean players) {
        int newer = archive.version().compareTo(installed.version());
        return !archive.sha256().equals(installed.sha256()) && (players ? newer > 0 : newer >= 0);
    }

    /**
     * Whether the entry or an update the player dropped keeps the jar's copy out: an entry or a waiting
     * update of the add-on holding a pack the jar's copy does not, which replacing it would take away,
     * or a waiting update of the jar's version or higher.
     */
    private static boolean held(Carried archive, Path entry, Path cache) throws IOException {
        if (!archive.uuids().containsAll(manifests(entry).stream().map(PackManifest::uuid).toList())) return true;
        return PendingUpdates.waiting(cache).stream()
            .map(update -> manifests(update.entry()))
            .filter(waiting -> waiting.stream().anyMatch(manifest -> archive.uuids().contains(manifest.uuid())))
            .anyMatch(waiting -> newest(waiting).compareTo(archive.version()) >= 0
                || !archive.uuids().containsAll(waiting.stream().map(PackManifest::uuid).toList()));
    }

    /** Stages the jar's copy to replace the entry, and what the record then says of it. */
    private static Installed staged(Carried archive, Installed installed, Path cache) throws IOException {
        // A folder the player installed is replaced by the archive, which needs its extension to be read.
        String file = Archives.isArchive(Path.of(installed.file())) ? installed.file() : installed.file() + ".mcaddon";
        Path named = cache.resolve("bundled-update").resolve(file);
        Files.createDirectories(named.getParent());
        Files.copy(archive.file(), named, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        PendingUpdates.stage(cache, List.of(new PendingUpdates.Update(named, List.of(installed.file()))));
        Files.delete(named);
        return new Installed(file, archive.sha256(), archive.version());
    }

    /** The header uuids each entry of `addons/` carries, read from its manifests without unpacking it. */
    private static Map<Path, Set<UUID>> headers(Path addons) throws IOException {
        Map<Path, Set<UUID>> headers = new LinkedHashMap<>();
        if (!Files.isDirectory(addons)) return headers;
        try (Stream<Path> entries = Files.list(addons)) {
            for (Path entry : entries.sorted().toList()) {
                headers.put(entry, manifests(entry).stream().map(PackManifest::uuid).collect(Collectors.toSet()));
            }
        }
        return headers;
    }

    /** The manifests in an archive or a folder; none for anything else, or for one that cannot be read. */
    static List<PackManifest> manifests(Path entry) {
        try {
            if (Files.isDirectory(entry)) {
                try (Stream<Path> walk = Files.walk(entry, 5)) {
                    List<PackManifest> found = new ArrayList<>();
                    for (Path file : walk.filter(path -> "manifest.json".equals(path.getFileName().toString()))
                        .toList()) {
                        found.add(PackManifest.tryFrom(Json.parseObject(file)));
                    }
                    return found.stream().filter(Objects::nonNull).toList();
                }
            }
            if (!Archives.isArchive(entry)) return List.of();
            try (ZipFile zip = new ZipFile(entry.toFile())) {
                List<PackManifest> found = new ArrayList<>();
                for (var item : zip.stream().filter(one -> one.getName().endsWith("manifest.json")).toList()) {
                    try (InputStream in = zip.getInputStream(item)) {
                        found.add(PackManifest.tryFrom(Json.parse(in).getAsJsonObject()));
                    }
                }
                return found.stream().filter(Objects::nonNull).toList();
            }
        } catch (IOException | RuntimeException unreadable) {
            return List.of();
        }
    }

    private static Map<String, Installed> read(Path file) {
        Map<String, Installed> record = new LinkedHashMap<>();
        if (!Files.isRegularFile(file)) return record;
        try {
            JsonObject installed = Json.parseObject(file).getAsJsonObject("installed");
            if (installed == null) return record;
            installed.entrySet().forEach(entry -> {
                JsonObject one = entry.getValue().getAsJsonObject();
                record.put(entry.getKey(), new Installed(Json.text(one, "file", ""), Json.text(one, "sha256", ""),
                    Objects.requireNonNullElse(SemVer.tryFrom(one.get("version")), SemVer.ZERO)));
            });
        } catch (IOException | RuntimeException unreadable) {
            McAddon.LOGGER.error("Could not read {}; the add-ons Bedbug carries are taken as never installed.",
                file, unreadable);
        }
        return record;
    }

    private static void write(Path file, Map<String, Installed> record) {
        JsonObject installed = new JsonObject();
        record.forEach((name, one) -> {
            JsonObject json = new JsonObject();
            json.addProperty("file", one.file());
            json.addProperty("sha256", one.sha256());
            json.addProperty("version", one.version().toString());
            installed.add(name, json);
        });
        JsonObject root = new JsonObject();
        root.addProperty("format", 1);
        root.add("installed", installed);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            McAddon.LOGGER.error("Could not write {}.", file, failure);
        }
    }

    /** The highest version among the manifests, which is the add-on's. */
    private static SemVer newest(List<PackManifest> manifests) {
        return manifests.stream().map(PackManifest::version).filter(Objects::nonNull)
            .max(SemVer::compareTo).orElse(SemVer.ZERO);
    }
}
