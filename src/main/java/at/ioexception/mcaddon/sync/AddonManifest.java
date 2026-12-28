package at.ioexception.mcaddon.sync;

import at.ioexception.mcaddon.util.LangText;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The add-ons a server plays with, as it tells a client joining it.
 *
 * Each add-on is one archive, named by the sha256 of its bytes, with the packs inside it beside it
 * for the messages a player reads. An archive the server holds only so that its registry entries
 * have a source is listed as not active: a client registers it and offers none of it.
 *
 * A build before the protocol number writes no `protocol`, which reads as 0 and matches no build.
 * `modVersion` stays where those builds read it, so they name both versions when they refuse.
 *
 * @param modVersion the version of this mod the server runs, named when a client refuses it
 * @param protocol   the server's {@link at.ioexception.mcaddon.McAddon#PROTOCOL}
 */
public record AddonManifest(String modVersion, int protocol, List<Entry> entries) {
    /** The most characters a manifest may take on the wire. */
    public static final int MAX_LENGTH = 262_144;

    /** A megabyte as every screen of Bedbug counts one, a million bytes. */
    private static final long MEGABYTE = 1_000_000;

    /** The most archives one server may ask a client to hold at once. */
    static final int MAX_ARCHIVES = 64;

    /** The largest archive a client takes from a server. */
    static final long MAX_ARCHIVE = 256 * MEGABYTE;

    /** The most a client downloads to join one server. */
    static final long MAX_TOTAL = 1000 * MEGABYTE;

    /** What a client keeps free on its disk, whatever a server asks it to hold. */
    static final long FREE_MARGIN = 512 * MEGABYTE;

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final int MAX_NAME = 256;
    private static final Gson GSON = new Gson();

    /**
     * @param registry the digest of what the archive's objects sync, as the server's conversion
     *                 reads them ({@link at.ioexception.mcaddon.registry.AddonRegistry#syncedDigest})
     */
    public record Entry(String sha256, long size, boolean active, List<PackId> packs, String registry) {
        /**
         * Why a client refuses this archive once it has read it itself, or nothing when its
         * objects sync the same as on the server.
         *
         * @param ownDigest  what the client's reading of the archive syncs
         * @param modVersion the version of this mod the server runs
         * @param ownVersion the version of this mod the client runs
         */
        public Optional<LangText> builtOtherwise(String ownDigest, String modVersion, String ownVersion) {
            if (ownDigest.equals(registry)) return Optional.empty();
            return Optional.of(LangText.of("mcaddon.join.registry", name(), modVersion, ownVersion));
        }

        /** The name a player knows this add-on by. */
        public String name() {
            return packs.isEmpty() ? sha256.substring(0, 8) : packs.get(0).name() + " " + packs.get(0).version();
        }
    }

    public record PackId(String uuid, String version, String name) {
    }

    public String encode() {
        return GSON.toJson(this);
    }

    /** Reads what a server sent, refusing anything that is not a manifest this mod would write. */
    public static AddonManifest decode(String json) {
        AddonManifest manifest;
        try {
            manifest = GSON.fromJson(json, AddonManifest.class);
        } catch (JsonParseException malformed) {
            throw new IllegalArgumentException("the server's add-on list is not readable", malformed);
        }
        if (manifest == null || manifest.modVersion() == null || manifest.entries() == null) {
            throw new IllegalArgumentException("the server's add-on list is empty");
        }
        for (Entry entry : manifest.entries()) {
            if (entry == null || entry.sha256() == null || !SHA256.matcher(entry.sha256()).matches()) {
                throw new IllegalArgumentException("the server's add-on list names an archive by no digest");
            }
            // A build before the protocol number sends none, and is refused by its protocol.
            if (entry.registry() != null && !SHA256.matcher(entry.registry()).matches()) {
                throw new IllegalArgumentException("the server's add-on list names an archive by no registry digest");
            }
            if (entry.packs() == null || entry.size() <= 0 || entry.packs().stream().anyMatch(pack -> pack == null
                || pack.name() == null || pack.name().length() > MAX_NAME || pack.version() == null
                || pack.uuid() == null || pack.version().length() > MAX_NAME || pack.uuid().length() > MAX_NAME)) {
                throw new IllegalArgumentException("the server's add-on list describes an archive it cannot");
            }
        }
        return manifest;
    }

    /** The archives a client holding `held` still has to fetch. */
    public List<Entry> toFetch(Set<String> held) {
        return entries.stream().filter(entry -> !held.contains(entry.sha256())).toList();
    }

    /**
     * Why a client refuses to take these add-ons, in the words the player reads, or nothing when it
     * takes them. Asked before anything is requested, so a refused server costs no download.
     *
     * @param ownProtocol the protocol number of the build the client runs
     * @param ownVersion  the version of this mod the client runs, named when the numbers differ
     * @param held       the archives the client already holds
     * @param free       the bytes free where the client keeps what it receives
     */
    public Optional<LangText> refusal(int ownProtocol, String ownVersion, Set<String> held, long free) {
        if (protocol != ownProtocol) {
            return Optional.of(LangText.of("mcaddon.join.version", modVersion, ownVersion));
        }
        if (entries.size() > MAX_ARCHIVES) {
            return Optional.of(LangText.of("mcaddon.join.too_many", entries.size(), MAX_ARCHIVES));
        }
        List<Entry> missing = toFetch(held);
        Optional<Entry> oversized = missing.stream().filter(entry -> entry.size() > MAX_ARCHIVE).findFirst();
        if (oversized.isPresent()) {
            return Optional.of(LangText.of("mcaddon.join.too_large", oversized.get().name(),
                megabytes(oversized.get().size()), megabytes(MAX_ARCHIVE)));
        }
        long total = missing.stream().mapToLong(Entry::size).sum();
        if (total > MAX_TOTAL) {
            return Optional.of(LangText.of("mcaddon.join.total_too_large", megabytes(total), megabytes(MAX_TOTAL)));
        }
        if (total > free - FREE_MARGIN) {
            return Optional.of(LangText.of("mcaddon.join.disk", megabytes(total),
                megabytes(Math.max(0, free - FREE_MARGIN))));
        }
        return Optional.empty();
    }

    static String megabytes(long bytes) {
        return wholeMegabytes(bytes) + " MB";
    }

    /** A byte count in megabytes, a part of one counting as one. */
    public static long wholeMegabytes(long bytes) {
        return (bytes + MEGABYTE - 1) / MEGABYTE;
    }
}
