package at.ioexception.mcaddon.pack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * What `addons/` holds and what waits in the cache to go there, which a dropped add-on is compared
 * with. Read from the files, so an add-on copied in during this run counts as soon as it lies there,
 * whether or not it is registered yet. An entry queued for removal does not count.
 */
public final class HeldAddons {
    /** One entry of `addons/`, or one update waiting to go there, with the version of each pack it holds. */
    private record Held(Path path, String entry, boolean waiting, Map<UUID, SemVer> packs) {
        boolean shares(Map<UUID, SemVer> other) {
            return other.keySet().stream().anyMatch(packs::containsKey);
        }
    }

    public enum Kind {
        /** No held entry holds any of its packs. */
        NEW,
        /** An entry of `addons/` holds the same files. */
        INSTALLED,
        /** An entry of `addons/` holds a higher version of one of its packs. */
        OLDER,
        /** A waiting update holds the same files or a higher version of one of its packs. */
        WAITING,
        /** It holds only some of the packs of the entries it would replace, and the drop holds no others. */
        PARTIAL,
        /** It replaces the entries holding its packs at the next start. */
        UPDATE
    }

    /**
     * How a dropped add-on meets what is held.
     *
     * @param from the held version of the pack it was compared on, or null for a new one
     * @param to its own version of that pack, or null for a new one
     * @param replaces the entries of `addons/` holding one of its packs, which an update takes the place of;
     *     for a partial one, every entry and waiting update it would take away
     */
    public record Match(Kind kind, SemVer from, SemVer to, List<String> replaces) {
    }

    private final List<Held> held;

    private HeldAddons(List<Held> held) {
        this.held = held;
    }

    public static HeldAddons read(Path addons, Path cache) throws IOException {
        List<Held> found = new ArrayList<>();
        if (Files.isDirectory(addons)) {
            try (Stream<Path> listed = Files.list(addons)) {
                for (Path entry : listed.sorted().toList()) {
                    String name = entry.getFileName().toString();
                    if (!PendingUpdates.removing(cache, name)) found.add(held(entry, name, false));
                }
            }
        }
        for (PendingUpdates.Waiting update : PendingUpdates.waiting(cache)) {
            found.add(held(update.entry(), update.entry().getFileName().toString(), true));
        }
        return new HeldAddons(found.stream().filter(one -> !one.packs().isEmpty()).toList());
    }

    private static Held held(Path path, String entry, boolean waiting) {
        Map<UUID, SemVer> packs = new LinkedHashMap<>();
        BundledAddons.manifests(path).forEach(manifest ->
            packs.merge(manifest.uuid(), Objects.requireNonNullElse(manifest.version(), SemVer.ZERO),
                (first, second) -> first.compareTo(second) >= 0 ? first : second));
        return new Held(path, entry, waiting, packs);
    }

    /** The header uuids of every pack an entry of `addons/` or a waiting update holds. */
    public Set<UUID> packs() {
        Set<UUID> packs = new HashSet<>();
        held.forEach(one -> packs.addAll(one.packs().keySet()));
        return packs;
    }

    /**
     * How the add-on at `source`, holding `packs`, meets what is held. `alongside` are the header uuids
     * of the other add-ons of the same drop that install with it, which may hold the rest of an entry
     * this one updates in part.
     */
    public Match match(Path source, Map<UUID, SemVer> packs, Set<UUID> alongside) throws IOException {
        List<Held> sharing = held.stream().filter(one -> one.shares(packs)).toList();
        if (sharing.isEmpty()) return new Match(Kind.NEW, null, null, List.of());

        String digest = Archives.contentSha256(source);
        List<String> replaces = sharing.stream().filter(one -> !one.waiting()).map(Held::entry).toList();
        for (Held one : sharing) {
            if (digest.equals(Archives.contentSha256(one.path()))) {
                return compared(one.waiting() ? Kind.WAITING : Kind.INSTALLED, one, packs, replaces);
            }
        }
        // An entry of `addons/` decides before a waiting update, which is what the message names.
        Comparator<Held> installedFirst = Comparator.comparing(Held::waiting);
        Optional<Held> newer = sharing.stream().sorted(installedFirst)
            .filter(one -> packs.entrySet().stream().anyMatch(pack -> one.packs().containsKey(pack.getKey())
                && pack.getValue().compareTo(one.packs().get(pack.getKey())) < 0))
            .findFirst();
        if (newer.isPresent()) {
            return compared(newer.get().waiting() ? Kind.WAITING : Kind.OLDER, newer.get(), packs, replaces);
        }

        Set<UUID> needed = new HashSet<>();
        // A waiting update it supersedes goes as well, so it has to hold that update's packs too.
        sharing.forEach(one -> needed.addAll(one.packs().keySet()));
        Set<UUID> given = new HashSet<>(packs.keySet());
        given.addAll(alongside);
        Held first = sharing.stream().sorted(installedFirst).findFirst().orElseThrow();
        if (given.containsAll(needed)) return compared(Kind.UPDATE, first, packs, replaces);
        return compared(Kind.PARTIAL, first, packs, sharing.stream().map(Held::entry).toList());
    }

    private static Match compared(Kind kind, Held one, Map<UUID, SemVer> packs, List<String> replaces) {
        UUID on = packs.keySet().stream().filter(one.packs()::containsKey)
            .max(Comparator.comparing(uuid -> one.packs().get(uuid))).orElseThrow();
        return new Match(kind, one.packs().get(on), packs.get(on), replaces);
    }
}
