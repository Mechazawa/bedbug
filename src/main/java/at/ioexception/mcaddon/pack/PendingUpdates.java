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
import java.util.Collection;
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
     * The names of the entries of `addons/` a waiting update replaces, as a JSON array. A staging puts
     * its updates in one numbered folder of `pending/`, each in a numbered folder of its own holding
     * this note and the entry under the name it is installed by, so two updates of one name never meet.
     * A numbered folder of `pending/` holding this note itself is one update. An entry lying in
     * `pending/` itself, with a note beside it named after it with this suffix and holding the one name
     * it replaces, is an update too.
     */
    private static final String REPLACES = ".replaces";
    /**
     * The updates a staging takes the place of, as a JSON array of their places under `pending/`. They
     * stay on disk until the staging that names them is in place, and no longer count from then on.
     */
    private static final String SUPERSEDES = ".supersedes";

    private PendingUpdates() {
    }

    /** An update to stage: the entry to copy into the queue and the entries of `addons/` it replaces. */
    public record Update(Path source, List<String> replaces) {
    }

    /** An update waiting in `pending/`: the entry it puts into `addons/` and the entries it takes out. */
    public record Waiting(Path entry, Path note, List<String> replaces) {
        /** The folder holding the update, or its entry where it lies in `pending/` itself. */
        Path place() {
            return note.getFileName().toString().equals(REPLACES) ? note.getParent() : entry;
        }

        void forget() throws IOException {
            if (Files.exists(entry)) Archives.delete(entry);
            Files.deleteIfExists(note);
            if (note.getFileName().toString().equals(REPLACES)) Files.deleteIfExists(note.getParent());
        }
    }

    /**
     * Queues a copy of each update in `cache` to replace its entries of `addons/` at the next start,
     * in place of every update waiting with a pack of the same add-on, which they supersede and whose
     * entries each one sharing a pack with it replaces as well.
     *
     * The updates are copied into `staging/` and moved into `pending/` in one step, so a game stopped
     * part way leaves the earlier updates waiting and none of these.
     */
    public static void stage(Path cache, List<Update> updates) throws IOException {
        List<Waiting> earlier = waiting(cache);
        List<Waiting> superseded = new ArrayList<>();
        List<Set<String>> replacing = new ArrayList<>();
        for (Update update : updates) {
            Set<UUID> holds = headerUuids(BundledAddons.manifests(update.source()));
            Set<String> names = new LinkedHashSet<>(update.replaces());
            earlier.stream()
                .filter(one -> !Collections.disjoint(holds, headerUuids(BundledAddons.manifests(one.entry()))))
                .forEach(one -> {
                    names.addAll(one.replaces());
                    if (!superseded.contains(one)) superseded.add(one);
                });
            replacing.add(names);
        }

        Path pending = Files.createDirectories(cache.resolve("pending"));
        Path staging = cache.resolve("staging");
        if (Files.exists(staging)) Archives.delete(staging);
        Files.createDirectories(staging);
        try {
            for (int i = 0; i < updates.size(); i++) {
                Path source = updates.get(i).source();
                Path folder = Files.createDirectories(staging.resolve(Integer.toString(i + 1)));
                Archives.copy(source, folder.resolve(source.getFileName().toString()));
                Files.writeString(folder.resolve(REPLACES), names(replacing.get(i)), StandardCharsets.UTF_8);
            }
            Files.writeString(staging.resolve(SUPERSEDES),
                names(superseded.stream().map(one -> placeName(pending, one)).toList()), StandardCharsets.UTF_8);
            int number = 1;
            while (Files.exists(pending.resolve(Integer.toString(number)))) number++;
            Files.move(staging, pending.resolve(Integer.toString(number)), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException failure) {
            Archives.delete(staging);
            throw failure;
        }
        forgetSuperseded(cache);
    }

    private static String names(Collection<String> names) {
        JsonArray array = new JsonArray();
        names.forEach(array::add);
        return array.toString();
    }

    private static String placeName(Path pending, Waiting update) {
        return pending.relativize(update.place()).toString();
    }

    /**
     * Forgets every update a staging in `pending/` names as superseded, and then the staging's note,
     * which finishes a staging a stopped game left part way.
     */
    private static void forgetSuperseded(Path cache) throws IOException {
        Path pending = cache.resolve("pending");
        Set<String> superseded = superseded(pending);
        for (Waiting update : listed(pending)) {
            if (superseded.contains(placeName(pending, update))) update.forget();
        }
        for (Path note : supersedeNotes(pending)) Files.delete(note);
    }

    /** Every update waiting in `cache` that no later staging supersedes, the oldest first. */
    public static List<Waiting> waiting(Path cache) throws IOException {
        Path pending = cache.resolve("pending");
        Set<String> superseded = superseded(pending);
        return listed(pending).stream().filter(update -> !superseded.contains(placeName(pending, update))).toList();
    }

    private static List<Waiting> listed(Path pending) throws IOException {
        if (!Files.isDirectory(pending)) return List.of();
        List<Waiting> found = new ArrayList<>();
        List<Path> numbered = new ArrayList<>();
        try (Stream<Path> listed = Files.list(pending)) {
            for (Path path : listed.sorted().toList()) {
                String name = path.getFileName().toString();
                Path besideNote = pending.resolve(name + REPLACES);
                if (Files.isRegularFile(besideNote)) {
                    found.add(new Waiting(path, besideNote, notes(besideNote)));
                } else if (Files.isDirectory(path)) {
                    numbered.add(path);
                }
            }
        }
        numbered.sort(Comparator.comparing(PendingUpdates::number));
        for (Path folder : numbered) {
            if (Files.isRegularFile(folder.resolve(REPLACES))) {
                inFolder(folder).ifPresent(found::add);
                continue;
            }
            List<Path> inside;
            try (Stream<Path> listed = Files.list(folder)) {
                inside = listed.filter(Files::isDirectory).sorted(Comparator.comparing(PendingUpdates::number))
                    .toList();
            }
            for (Path update : inside) {
                if (Files.isRegularFile(update.resolve(REPLACES))) inFolder(update).ifPresent(found::add);
            }
        }
        return found;
    }

    /** The update in a folder holding its note and its entry, or nothing while the entry is missing. */
    private static Optional<Waiting> inFolder(Path folder) throws IOException {
        try (Stream<Path> inside = Files.list(folder)) {
            Optional<Path> entry = inside.filter(path -> !path.getFileName().toString().equals(REPLACES))
                .findFirst();
            if (entry.isEmpty()) return Optional.empty();
            return Optional.of(new Waiting(entry.get(), folder.resolve(REPLACES), notes(folder.resolve(REPLACES))));
        }
    }

    private static List<Path> supersedeNotes(Path pending) throws IOException {
        if (!Files.isDirectory(pending)) return List.of();
        try (Stream<Path> listed = Files.list(pending)) {
            return listed.map(folder -> folder.resolve(SUPERSEDES)).filter(Files::isRegularFile).toList();
        }
    }

    private static Set<String> superseded(Path pending) throws IOException {
        Set<String> names = new HashSet<>();
        for (Path note : supersedeNotes(pending)) names.addAll(array(note));
        return names;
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
        if (!note.getFileName().toString().equals(REPLACES)) {
            String text = Files.readString(note, StandardCharsets.UTF_8);
            return text.isBlank() ? List.of() : List.of(text);
        }
        return array(note);
    }

    private static List<String> array(Path note) throws IOException {
        try {
            List<String> names = new ArrayList<>();
            JsonParser.parseString(Files.readString(note, StandardCharsets.UTF_8)).getAsJsonArray()
                .forEach(name -> names.add(name.getAsString()));
            return names;
        } catch (RuntimeException unreadable) {
            McAddon.LOGGER.warn("Could not read {}; it names no entry.", note);
            return List.of();
        }
    }

    /**
     * Queues every entry of {@link #removal} to be removed at the next start and drops its waiting
     * updates. Each entry's marker names the entries it was queued with, which {@link #keep} reads.
     */
    public static void remove(Path cache, Path addons, String entry) throws IOException {
        Path removing = Files.createDirectories(cache.resolve("removing"));
        Set<String> group = removal(addons, entry);
        for (String name : group) {
            Set<String> with = new LinkedHashSet<>(queuedWith(cache, name));
            with.addAll(group);
            Files.writeString(removing.resolve(name), names(with), StandardCharsets.UTF_8);
            forgetUpdate(cache, name);
        }
    }

    /** The entries a marker names as queued with its entry, none for a marker that names none. */
    private static List<String> queuedWith(Path cache, String entry) throws IOException {
        Path marker = cache.resolve("removing").resolve(entry);
        if (!Files.isRegularFile(marker) || Files.size(marker) == 0) return List.of();
        return array(marker);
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

    /**
     * Takes back the removal of `entry`, of every entry it was queued with and of every entry queued
     * with it. A marker naming none takes back what {@link #removal} takes with it now.
     */
    public static void keep(Path cache, Path addons, String entry) throws IOException {
        Path removing = cache.resolve("removing");
        Set<String> kept = new LinkedHashSet<>(List.of(entry));
        List<String> with = queuedWith(cache, entry);
        kept.addAll(with.isEmpty() ? removal(addons, entry) : with);
        if (Files.isDirectory(removing)) {
            try (Stream<Path> markers = Files.list(removing)) {
                for (Path marker : markers.toList()) {
                    String name = marker.getFileName().toString();
                    if (queuedWith(cache, name).contains(entry)) kept.add(name);
                }
            }
        }
        for (String name : kept) Files.deleteIfExists(removing.resolve(name));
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
            if (Files.exists(cache.resolve("staging"))) Archives.delete(cache.resolve("staging"));
            forgetSuperseded(cache);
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
            // What is left holds no whole update: a folder a staging emptied, or one a stopped game left.
            if (Files.exists(cache.resolve("pending"))) Archives.delete(cache.resolve("pending"));
        } catch (IOException failure) {
            McAddon.LOGGER.error("Could not put the waiting add-on updates in place.", failure);
        }
    }
}
