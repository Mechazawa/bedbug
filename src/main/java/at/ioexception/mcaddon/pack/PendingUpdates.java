package at.ioexception.mcaddon.pack;

import at.ioexception.mcaddon.McAddon;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Changes to `addons/` waiting for the next start: new versions of installed add-ons in
 * `.mcaddon/pending/`, and a marker in `.mcaddon/removing/` for each entry the player removed.
 *
 * A running game keeps the registries, the scripts and the converted packs of what it started with,
 * and reads a pack folder's files where they are, so both are put in place before `addons/` is read.
 * A removed entry and a replaced one move to `.mcaddon/replaced/`.
 */
public final class PendingUpdates {
    /**
     * The names of the entries of `addons/` a waiting update replaces, as a JSON array. An update waits
     * in a numbered folder of `pending/` holding this note and the entry under the name it is installed
     * by, so two updates of one name never meet. An entry lying in `pending/` itself, with a note
     * beside it named after it with this suffix and holding the one name it replaces, is an update too.
     */
    private static final String REPLACES = ".replaces";

    private PendingUpdates() {
    }

    /** An update waiting in `pending/`: the entry it puts into `addons/` and the entries it takes out. */
    public record Waiting(Path entry, Path note, List<String> replaces) {
        void forget() throws IOException {
            if (Files.exists(entry)) Archives.delete(entry);
            Files.deleteIfExists(note);
            if (note.getFileName().toString().equals(REPLACES)) Files.deleteIfExists(note.getParent());
        }
    }

    /**
     * Queues a copy of `source` in `cache` to replace the entries `replaces` of `addons/` at the next
     * start, in place of any update waiting with a pack of the same add-on, which this one supersedes
     * and whose entries it replaces as well. A waiting update is forgotten only once the copy is whole.
     */
    public static void stage(Path cache, Path source, List<String> replaces) throws IOException {
        Set<UUID> holds = headerUuids(BundledAddons.manifests(source));
        List<Waiting> superseded = waiting(cache).stream()
            .filter(earlier -> !Collections.disjoint(holds, headerUuids(BundledAddons.manifests(earlier.entry()))))
            .toList();
        Set<String> replacing = new LinkedHashSet<>(replaces);
        superseded.forEach(earlier -> replacing.addAll(earlier.replaces()));

        Path pending = Files.createDirectories(cache.resolve("pending"));
        int number = 1;
        while (Files.exists(pending.resolve(Integer.toString(number)))) number++;
        Path folder = Files.createDirectories(pending.resolve(Integer.toString(number)));
        try {
            Archives.copy(source, folder.resolve(source.getFileName().toString()));
            JsonArray names = new JsonArray();
            replacing.forEach(names::add);
            Files.writeString(folder.resolve(REPLACES), names.toString(), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException failure) {
            Archives.delete(folder);
            throw failure;
        }
        for (Waiting earlier : superseded) earlier.forget();
    }

    /** Every update waiting in `cache`, the oldest first. */
    public static List<Waiting> waiting(Path cache) throws IOException {
        Path pending = cache.resolve("pending");
        if (!Files.isDirectory(pending)) return List.of();
        List<Waiting> found = new ArrayList<>();
        List<Path> numbered = new ArrayList<>();
        try (Stream<Path> listed = Files.list(pending)) {
            for (Path path : listed.sorted().toList()) {
                String name = path.getFileName().toString();
                if (Files.isRegularFile(path.resolve(REPLACES))) {
                    numbered.add(path);
                } else if (!name.endsWith(REPLACES)) {
                    found.add(new Waiting(path, pending.resolve(name + REPLACES),
                        notes(pending.resolve(name + REPLACES))));
                }
            }
        }
        numbered.sort(Comparator.comparing(PendingUpdates::number));
        for (Path folder : numbered) {
            try (Stream<Path> inside = Files.list(folder)) {
                Optional<Path> entry = inside.filter(path -> !path.getFileName().toString().equals(REPLACES))
                    .findFirst();
                if (entry.isPresent()) {
                    found.add(new Waiting(entry.get(), folder.resolve(REPLACES), notes(folder.resolve(REPLACES))));
                }
            }
        }
        return found;
    }

    private static long number(Path folder) {
        try {
            return Long.parseLong(folder.getFileName().toString());
        } catch (NumberFormatException named) {
            return Long.MAX_VALUE;
        }
    }

    private static List<String> notes(Path note) throws IOException {
        if (!Files.isRegularFile(note)) return List.of();
        String text = Files.readString(note, StandardCharsets.UTF_8);
        if (!note.getFileName().toString().equals(REPLACES)) return text.isBlank() ? List.of() : List.of(text);
        try {
            List<String> names = new ArrayList<>();
            JsonParser.parseString(text).getAsJsonArray().forEach(name -> names.add(name.getAsString()));
            return names;
        } catch (RuntimeException unreadable) {
            McAddon.LOGGER.warn("Could not read {}; the update replaces no entry.", note);
            return List.of();
        }
    }

    /** Queues every entry of {@link #removal} to be removed at the next start and drops its waiting updates. */
    public static void remove(Path cache, Path addons, String entry) throws IOException {
        Path removing = cache.resolve("removing");
        Files.createDirectories(removing);
        for (String name : removal(addons, entry)) {
            if (!removing(cache, name)) Files.createFile(removing.resolve(name));
            forgetUpdate(cache, name);
        }
    }

    /**
     * The entries of `addons/` that removing `entry` takes with it: each holding a pack that one of
     * them holds too, such as an older copy, and each holding the other half of one, a resource or a
     * behaviour pack in a file of its own that nothing staying behind depends on.
     */
    public static Set<String> removal(Path addons, String entry) throws IOException {
        Map<String, List<PackManifest>> entries = new LinkedHashMap<>();
        try (Stream<Path> listed = Files.list(addons)) {
            listed.sorted().forEach(path ->
                entries.put(path.getFileName().toString(), BundledAddons.manifests(path)));
        }
        Set<String> taken = new LinkedHashSet<>(List.of(entry));
        List<String> found;
        do {
            found = entries.keySet().stream()
                .filter(name -> !taken.contains(name) && goesWith(name, taken, entries))
                .toList();
            taken.addAll(found);
        } while (!found.isEmpty());
        return taken;
    }

    private static boolean goesWith(String name, Set<String> taken, Map<String, List<PackManifest>> entries) {
        List<PackManifest> other = entries.get(name);
        List<PackManifest> going = taken.stream().flatMap(one -> entries.getOrDefault(one, List.of()).stream())
            .toList();
        Set<UUID> uuids = headerUuids(other);
        if (!Collections.disjoint(uuids, headerUuids(going))) return true;
        boolean oneHalf = other.stream().map(PendingUpdates::isResources).distinct().count() == 1;
        boolean linked = oneHalf && other.stream().anyMatch(half -> going.stream()
            .anyMatch(pack -> isResources(pack) != isResources(half) && (needs(pack, half) || needs(half, pack))));
        return linked && entries.entrySet().stream()
            .filter(staying -> !staying.getKey().equals(name) && !taken.contains(staying.getKey()))
            .flatMap(staying -> staying.getValue().stream())
            .noneMatch(staying -> other.stream().anyMatch(half -> needs(staying, half)));
    }

    private static Set<UUID> headerUuids(List<PackManifest> manifests) {
        return manifests.stream().map(PackManifest::uuid).collect(Collectors.toSet());
    }

    private static boolean isResources(PackManifest manifest) {
        return manifest.has(PackManifest.ModuleType.RESOURCES);
    }

    private static boolean needs(PackManifest pack, PackManifest needed) {
        return pack.packDependencies().stream().anyMatch(one -> one.uuid().equals(needed.uuid()));
    }

    /** Takes back the removal of `entry` and of every entry {@link #removal} takes with it. */
    public static void keep(Path cache, Path addons, String entry) throws IOException {
        for (String name : removal(addons, entry)) Files.deleteIfExists(cache.resolve("removing").resolve(name));
    }

    /** Whether the entry of `addons/` is removed at the next start. */
    public static boolean removing(Path cache, String entry) {
        return Files.exists(cache.resolve("removing").resolve(entry));
    }

    private static void forgetUpdate(Path cache, String replaces) throws IOException {
        for (Waiting update : waiting(cache)) {
            if (update.replaces().contains(replaces)) update.forget();
        }
    }

    /** Takes every entry queued for removal out of `addons`. */
    static void applyRemovals(Path cache, Path addons) {
        Path removing = cache.resolve("removing");
        if (!Files.isDirectory(removing)) return;
        try (Stream<Path> markers = Files.list(removing)) {
            for (Path marker : markers.toList()) {
                String entry = marker.getFileName().toString();
                if (Files.exists(addons.resolve(entry))) {
                    retire(cache, addons, entry);
                    McAddon.LOGGER.info("Removed {}.", entry);
                }
                Files.delete(marker);
            }
        } catch (IOException failure) {
            McAddon.LOGGER.error("Could not remove the add-ons waiting to be removed.", failure);
        }
    }

    /** Moves an entry of `addons` to `replaced/` in `cache`. */
    private static void retire(Path cache, Path addons, String entry) throws IOException {
        Path kept = cache.resolve("replaced").resolve(entry);
        if (Files.exists(kept)) Archives.delete(kept);
        Files.createDirectories(kept.getParent());
        Files.move(addons.resolve(entry), kept, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Moves every update waiting in `cache` into `addons`, each in place of the entries it replaces. */
    static void apply(Path cache, Path addons) {
        // An entry an earlier update of this start put in place is that update's, whatever its name.
        Set<String> placed = new HashSet<>();
        try {
            for (Waiting update : waiting(cache)) {
                for (String replaces : update.replaces()) {
                    if (!placed.contains(replaces) && Files.exists(addons.resolve(replaces))) {
                        retire(cache, addons, replaces);
                    }
                }
                Path target = McAddonPaths.free(addons, update.entry().getFileName().toString(), Set.of());
                placed.add(target.getFileName().toString());
                Files.createDirectories(addons);
                Files.move(update.entry(), target);
                update.forget();
                McAddon.LOGGER.info("Updated {} to {}.", String.join(", ", update.replaces()), target.getFileName());
            }
        } catch (IOException failure) {
            McAddon.LOGGER.error("Could not put the waiting add-on updates in place.", failure);
        }
    }
}
