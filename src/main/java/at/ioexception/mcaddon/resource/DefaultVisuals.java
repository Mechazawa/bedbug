package at.ioexception.mcaddon.resource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;

/**
 * Mojang's files Bedrock draws Vibrant Visuals from: the `atmospherics/`, `lighting/`,
 * `color_grading/`, `water/` and `fogs/` files of its resource pack and the client biome files naming
 * them. None of them ships with the mod. A client downloads them from Mojang's public
 * `bedrock-samples` repository, pinned to the commit `/mcaddon/default_visuals.tsv` names, and keeps
 * every file whose bytes match the SHA-256 listed beside its path.
 */
public record DefaultVisuals(String commit, List<Listed> files) {
    private static final String LIST = "/mcaddon/default_visuals.tsv";
    /** Where Mojang's repository serves its files by commit and path. */
    public static final URI SOURCE = URI.create("https://raw.githubusercontent.com/Mojang/bedrock-samples/");
    /** How many files are fetched at once. */
    private static final int AT_ONCE = 6;

    /** One file, by its path in the repository, the SHA-256 of its bytes and their count. */
    public record Listed(String path, String sha256, long size) {
    }

    /** Fetches the bytes behind an address. */
    @FunctionalInterface
    public interface Fetcher {
        byte[] get(URI address) throws IOException;
    }

    public static DefaultVisuals listed() {
        try (InputStream stream = DefaultVisuals.class.getResourceAsStream(LIST)) {
            if (stream == null) throw new IOException("missing " + LIST);
            return read(new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).lines().toList());
        } catch (IOException unreadable) {
            throw new IllegalStateException("Could not read " + LIST, unreadable);
        }
    }

    /** The list written as `commit<TAB><sha>` and then `<path><TAB><sha256><TAB><size>` per line. */
    public static DefaultVisuals read(List<String> lines) {
        String commit = lines.stream().filter(line -> line.startsWith("commit\t"))
            .map(line -> line.substring("commit\t".length())).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("the list names no commit"));
        List<Listed> files = lines.stream()
            .filter(line -> !line.isBlank() && !line.startsWith("commit\t"))
            .map(line -> line.split("\t"))
            .map(fields -> new Listed(fields[0], fields[1], Long.parseLong(fields[2])))
            .toList();
        return new DefaultVisuals(commit, files);
    }

    /** The folder the files of this commit are kept in, under the mod's cache. */
    public Path folder(Path cache) {
        return cache.resolve("default-visuals").resolve(commit);
    }

    /** The bytes of every listed file together. */
    public long size() {
        return files.stream().mapToLong(Listed::size).sum();
    }

    /** Where one file is fetched from, under a source serving the repository as {@link #SOURCE} does. */
    public URI source(URI base, Listed file) {
        return base.resolve(commit + "/" + file.path());
    }

    /** The listed files the folder lacks or holds with other bytes. */
    public List<Listed> missing(Path folder) {
        return files.stream().filter(file -> !held(folder, file)).toList();
    }

    /**
     * Fetches every file the folder lacks, a few at a time, writing each only once its bytes match the
     * list. A file is written beside its place and moved in, so a folder never holds half a file.
     *
     * @param base where the files are fetched from, {@link #SOURCE} or a source serving it the same way
     * @param held hears how many bytes of the listed files the folder holds after each one arrives
     * @throws IOException at the first file that cannot be fetched or does not match, with the
     *     files already written kept
     */
    public void fetch(Path folder, URI base, Fetcher fetcher, LongConsumer held) throws IOException {
        List<Listed> wanted = missing(folder);
        AtomicLong bytes = new AtomicLong(size() - wanted.stream().mapToLong(Listed::size).sum());
        try (ExecutorService pool = Executors.newFixedThreadPool(AT_ONCE)) {
            List<Future<?>> jobs = wanted.stream().<Future<?>>map(file -> pool.submit(() -> {
                write(folder, file, fetcher.get(source(base, file)));
                held.accept(bytes.addAndGet(file.size()));
                return null;
            })).toList();
            for (Future<?> job : jobs) {
                try {
                    job.get();
                } catch (ExecutionException failed) {
                    pool.shutdownNow();
                    throw failed.getCause() instanceof IOException io ? io : new IOException(failed.getCause());
                } catch (InterruptedException stopped) {
                    pool.shutdownNow();
                    Thread.currentThread().interrupt();
                    throw new IOException("stopped", stopped);
                }
            }
        }
    }

    private static void write(Path folder, Listed file, byte[] bytes) throws IOException {
        if (!file.sha256().equals(sha256(bytes))) {
            throw new IOException(file.path() + " does not match its listed SHA-256");
        }
        place(folder.resolve(file.path()), bytes);
    }

    /** Writes the bytes beside the target and moves them in, so the target is never half written. */
    static void place(Path target, byte[] bytes) throws IOException {
        Files.createDirectories(target.getParent());
        Path written = Files.createTempFile(target.getParent(), ".download", ".part");
        try {
            Files.write(written, bytes);
            Files.move(written, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(written);
        }
    }

    /** The folder Bedrock's resource pack was fetched into, to be read like a pack's own. */
    public static Path resourcePack(Path folder) {
        return folder.resolve("resource_pack");
    }

    static boolean held(Path folder, Listed file) {
        Path path = folder.resolve(file.path());
        try {
            return Files.isRegularFile(path) && file.sha256().equals(sha256(Files.readAllBytes(path)));
        } catch (IOException unreadable) {
            return false;
        }
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }
}
