package at.ioexception.mcaddon.pack;

import at.ioexception.mcaddon.McAddon;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.stream.Stream;

/**
 * New versions of installed add-ons, waiting in `.mcaddon/pending/` for the next start.
 *
 * A running game keeps the registries, the scripts and the converted packs of the version it started
 * with, so an update is put in place before `addons/` is read: the entry it replaces moves to
 * `.mcaddon/replaced/` and the new one takes its name.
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

    /** Moves every update waiting in `cache` into `addons`, each in place of the entry it replaces. */
    static void apply(Path cache, Path addons) {
        Path pending = cache.resolve("pending");
        if (!Files.isDirectory(pending)) return;
        try (Stream<Path> waiting = Files.list(pending)) {
            for (Path update : waiting.filter(path -> !path.getFileName().toString().endsWith(REPLACES)).toList()) {
                Path note = pending.resolve(update.getFileName() + REPLACES);
                String replaces = Files.isRegularFile(note) ? Files.readString(note, StandardCharsets.UTF_8) : "";
                Path old = addons.resolve(replaces);
                if (!replaces.isBlank() && Files.exists(old)) {
                    Path kept = cache.resolve("replaced").resolve(replaces);
                    if (Files.exists(kept)) Archives.delete(kept);
                    Files.createDirectories(kept.getParent());
                    Files.move(old, kept, StandardCopyOption.REPLACE_EXISTING);
                }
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
