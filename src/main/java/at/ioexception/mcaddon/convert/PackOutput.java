package at.ioexception.mcaddon.convert;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

/**
 * Where one conversion writes a converted pack, laid out as a Java resource and data pack.
 *
 * A conversion whose stamp matches the one a finished conversion left behind is stale: the files
 * are there already, so the writes here do nothing, and a writer only needs to ask `fresh()` to
 * skip work that has no use beyond writing.
 */
public final class PackOutput {
    private static final String MARKER = ".converted";

    private final Path root;
    private final String stamp;
    private final boolean fresh;

    private PackOutput(Path root, String stamp, boolean fresh) {
        this.root = root;
        this.stamp = stamp;
        this.fresh = fresh;
    }

    /** The output at `root` for a conversion stamped `stamp`, emptied when it was made from anything else. */
    public static PackOutput open(Path root, String stamp) throws IOException {
        boolean fresh = !sealed(root, stamp);
        if (fresh) {
            deleteRecursively(root);
            Files.createDirectories(root);
        }
        return new PackOutput(root, stamp, fresh);
    }

    /** Marks the output finished, so the next conversion with the same stamp keeps it. */
    public void seal() throws IOException {
        if (fresh) Files.writeString(root.resolve(MARKER), stamp);
    }

    public Path root() {
        return root;
    }

    public boolean fresh() {
        return fresh;
    }

    /** `data/<namespace>/<folder>/<path>.json`. */
    void json(DataFolder folder, Names.Identifier id, JsonObject content) throws IOException {
        json(data(folder, id, ".json"), content);
    }

    void text(DataFolder folder, Names.Identifier id, String extension, String content) throws IOException {
        if (!fresh) return;

        Path file = data(folder, id, extension);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    /** `assets/<namespace>/<relative>`. */
    void asset(String namespace, String relative, JsonObject content) throws IOException {
        json(assetFile(namespace, relative), content);
    }

    /** Where an asset goes, for a writer that copies or draws the file itself. */
    public Path assetFile(String namespace, String relative) {
        return root.resolve("assets").resolve(namespace).resolve(relative);
    }

    /** A file at the top of the pack, beside `assets` and `data`. */
    public void json(String relative, JsonObject content) throws IOException {
        json(root.resolve(relative), content);
    }

    private Path data(DataFolder folder, Names.Identifier id, String extension) {
        return root.resolve("data").resolve(id.namespace()).resolve(folder.folder())
            .resolve(id.path() + extension);
    }

    private void json(Path file, JsonObject content) throws IOException {
        if (!fresh) return;

        Files.createDirectories(file.getParent());
        Files.writeString(file, content.toString(), StandardCharsets.UTF_8);
    }

    /** Whether a conversion stamped `stamp` finished at `root`. */
    public static boolean sealed(Path root, String stamp) {
        return stamp.equals(readMarker(root));
    }

    private static String readMarker(Path root) {
        try {
            return Files.readString(root.resolve(MARKER));
        } catch (IOException missing) {
            return null;
        }
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (var walk = Files.walk(root)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }
}
