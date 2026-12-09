package at.ioexception.mcaddon.pack;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;

/** Where the mod looks for packs and where it keeps what it has converted. */
public final class McAddonPaths {
    private McAddonPaths() {
    }

    /** Packs the user drops in. Created on first run so it is discoverable without documentation. */
    public static Path addons() {
        return FabricLoader.getInstance().getGameDir().resolve("addons");
    }

    /** Extracted archives and converted output. Safe to delete; it is rebuilt from the packs. */
    public static Path cache() {
        return FabricLoader.getInstance().getGameDir().resolve(".mcaddon");
    }

    /**
     * `name` inside `directory`, or the same name with ` (2)`, ` (3)` and so on before its extension
     * where an entry already holds it.
     */
    public static Path free(Path directory, String name) {
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        Path candidate = directory.resolve(name);
        for (int copy = 2; java.nio.file.Files.exists(candidate); copy++) {
            candidate = directory.resolve(stem + " (" + copy + ")" + extension);
        }
        return candidate;
    }

    /** A path as a player reads it: absolute, with the home folder written as `~`. */
    public static String shown(Path path) {
        Path absolute = path.toAbsolutePath().normalize();
        Path home = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
        return absolute.startsWith(home) && !absolute.equals(home)
            ? "~" + java.io.File.separator + home.relativize(absolute) : absolute.toString();
    }
}
