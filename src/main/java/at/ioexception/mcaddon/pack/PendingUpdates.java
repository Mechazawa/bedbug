package at.ioexception.mcaddon.pack;

import at.ioexception.mcaddon.McAddon;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
    /** Beside each waiting entry, the name of the entry of `addons/` it replaces. */
    private static final String REPLACES = ".replaces";

    private PendingUpdates() {
    }

    /** Queues a copy of `source` in `cache` to replace the entry `replaces` of `addons/` at the next start. */
    public static void stage(Path cache, Path source, String replaces) throws IOException {
        Path pending = cache.resolve("pending");
        Path target = pending.resolve(source.getFileName().toString());
        if (Files.exists(target)) Archives.delete(target);
        Files.createDirectories(pending);
        Archives.copy(source, target);
        Files.writeString(pending.resolve(target.getFileName() + REPLACES), replaces, StandardCharsets.UTF_8);
    }

    /** Queues every entry of {@link #removal} to be removed at the next start and drops its waiting updates. */
    public static void remove(Path cache, Path addons, String entry) throws IOException {
        Path removing = cache.resolve("removing");
        Files.createDirectories(removing);
        for (String name : removal(addons, entry)) {
            if (!removing(cache, name)) Files.createFile(removing.resolve(name));
            forgetUpdate(cache.resolve("pending"), name);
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
        Set<UUID> uuids = uuids(other);
        if (!Collections.disjoint(uuids, uuids(going))) return true;
        boolean oneHalf = other.stream().map(PendingUpdates::isResources).distinct().count() == 1;
        boolean linked = oneHalf && other.stream().anyMatch(half -> going.stream()
            .anyMatch(pack -> isResources(pack) != isResources(half) && (needs(pack, half) || needs(half, pack))));
        return linked && entries.entrySet().stream()
            .filter(staying -> !staying.getKey().equals(name) && !taken.contains(staying.getKey()))
            .flatMap(staying -> staying.getValue().stream())
            .noneMatch(staying -> other.stream().anyMatch(half -> needs(staying, half)));
    }

    private static Set<UUID> uuids(List<PackManifest> manifests) {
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

    private static void forgetUpdate(Path pending, String replaces) throws IOException {
        if (!Files.isDirectory(pending)) return;
        try (Stream<Path> notes = Files.list(pending)) {
            for (Path note : notes.filter(path -> path.getFileName().toString().endsWith(REPLACES)).toList()) {
                if (!Files.readString(note, StandardCharsets.UTF_8).equals(replaces)) continue;
                String update = note.getFileName().toString();
                Path waiting = pending.resolve(update.substring(0, update.length() - REPLACES.length()));
                if (Files.exists(waiting)) Archives.delete(waiting);
                Files.delete(note);
            }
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

    /** Moves every update waiting in `cache` into `addons`, each in place of the entry it replaces. */
    static void apply(Path cache, Path addons) {
        Path pending = cache.resolve("pending");
        if (!Files.isDirectory(pending)) return;
        try (Stream<Path> waiting = Files.list(pending)) {
            for (Path update : waiting.filter(path -> !path.getFileName().toString().endsWith(REPLACES)).toList()) {
                Path note = pending.resolve(update.getFileName() + REPLACES);
                String replaces = Files.isRegularFile(note) ? Files.readString(note, StandardCharsets.UTF_8) : "";
                if (!replaces.isBlank() && Files.exists(addons.resolve(replaces))) retire(cache, addons, replaces);
                Path target = McAddonPaths.free(addons, update.getFileName().toString());
                Files.move(update, target);
                Files.deleteIfExists(note);
                McAddon.LOGGER.info("Updated {} to {}.", replaces, target.getFileName());
            }
        } catch (IOException failure) {
            McAddon.LOGGER.error("Could not put the waiting add-on updates in place.", failure);
        }
    }
}
