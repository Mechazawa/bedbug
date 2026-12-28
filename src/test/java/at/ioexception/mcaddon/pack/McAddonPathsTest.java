package at.ioexception.mcaddon.pack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A folder shown to a player writes the home folder as `~` and leaves any other path whole. A name for
 * a new entry of `addons/` leaves every entry there, and every name the same drop has taken, alone.
 */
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

    @TempDir
    Path directory;

    @Test
    void aNameTakenOnDiskOrInTheSameDropGetsANumberBeforeItsExtension() throws IOException {
        Files.writeString(directory.resolve("addon.mcaddon"), "installed");

        assertEquals("addon (2).mcaddon", McAddonPaths.free(directory, "addon.mcaddon", Set.of()).getFileName()
            .toString());
        assertEquals("addon (3).mcaddon", McAddonPaths.free(directory, "addon.mcaddon", Set.of("addon (2).mcaddon"))
            .getFileName().toString());
    }

    @Test
    void aFolderWithADotInItsNameIsNumberedAtTheEnd() throws IOException {
        Files.createDirectories(directory.resolve("My.Addon"));

        assertEquals("My.Addon (2)", McAddonPaths.free(directory, "My.Addon", Set.of()).getFileName().toString());
    }
}
