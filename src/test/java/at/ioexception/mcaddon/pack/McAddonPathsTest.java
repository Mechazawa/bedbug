package at.ioexception.mcaddon.pack;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A folder shown to a player writes the home folder as `~` and leaves any other path whole. */
class McAddonPathsTest {
    private static final Path HOME = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();

    @Test
    void aFolderInsideTheHomeFolderStartsWithATilde() {
        assertEquals("~" + File.separator + "games" + File.separator + "addons",
            McAddonPaths.shown(HOME.resolve("games").resolve("addons")));
    }

    @Test
    void aFolderOutsideTheHomeFolderIsShownWhole() {
        Path outside = HOME.getRoot().resolve("srv-" + HOME.getFileName()).resolve("addons");
        assertEquals(outside.toString(), McAddonPaths.shown(outside));
    }

    @Test
    void aFolderWhoseNameOnlyStartsLikeTheHomeFolderIsShownWhole() {
        Path beside = HOME.resolveSibling(HOME.getFileName() + "-other").resolve("addons");
        assertEquals(beside.toString(), McAddonPaths.shown(beside));
    }
}
