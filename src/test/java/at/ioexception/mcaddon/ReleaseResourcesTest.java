package at.ioexception.mcaddon;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The mod's own data reaches every world it is installed in, through `/place`, `/locate` and `/test`,
 * so the structures, pools and test environments the game tests need ship with the test mod alone.
 */
class ReleaseResourcesTest {
    @Test
    void theModShipsNoGameTestData() throws IOException, URISyntaxException {
        Path lang = Path.of(ReleaseResourcesTest.class.getClassLoader()
            .getResource("assets/mcaddon/lang/en_us.json").toURI());
        Path data = lang.getParent().getParent().getParent().getParent().resolve("data");
        List<String> test;
        try (Stream<Path> files = Files.walk(data)) {
            test = files.filter(Files::isRegularFile)
                .map(file -> data.relativize(file).toString().replace('\\', '/'))
                .filter(name -> name.contains("gametest") || name.contains("test_environment"))
                .toList();
        }
        assertEquals(List.of(), test);
    }
}
