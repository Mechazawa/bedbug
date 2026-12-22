package at.ioexception.mcaddon.pack;

import at.ioexception.mcaddon.McAddon;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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

    /**
     * Queues the entry `entry` of `addons/` for removal at the next start, with every other entry that
     * holds nothing but packs of the same add-on, which would otherwise be loaded in its place. An
     * update waiting for one of them is dropped.
     */
    public static void remove(Path cache, Path addons, String entry) throws IOException {
        Map<Path, Set<UUID>> headers = BundledAddons.headers(addons);
        Set<UUID> removed = headers.getOrDefault(addons.resolve(entry), Set.of());
        Path removing = cache.resolve("removing");
        Files.createDirectories(removing);
        for (Map.Entry<Path, Set<UUID>> other : headers.entrySet()) {
            String name = other.getKey().getFileName().toString();
            boolean copy = !other.getValue().isEmpty() && removed.containsAll(other.getValue());
            if (!copy && !name.equals(entry)) continue;
            if (!removing(cache, name)) Files.createFile(removing.resolve(name));
            forgetUpdate(cache.resolve("pending"), name);
        }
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
