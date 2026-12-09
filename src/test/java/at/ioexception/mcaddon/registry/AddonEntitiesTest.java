package at.ioexception.mcaddon.registry;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AddonEntitiesTest {
    private static final Pattern LABEL = Pattern.compile("case\\s+((?:\"[^\"]*\"\\s*,?\\s*)+)->");

    @Test
    void everyBehaviourTheGoalSwitchWiresIsListedAsImplemented() throws IOException {
        Set<String> unlisted = new TreeSet<>(goalSwitchLabels());
        unlisted.removeIf(AddonEntities::implemented);
        assertEquals(Set.of(), unlisted);
    }

    /** The labels of the switch in `AddonEntity.addBehaviour`, found by counting braces. */
    private static Set<String> goalSwitchLabels() throws IOException {
        Path source = Path.of("src/main/java/at/ioexception/mcaddon/entity/AddonEntity.java");
        while (!Files.exists(source)) {
            source = Path.of("..").resolve(source);
        }
        String body = Files.readString(source);
        int open = body.indexOf('{', body.indexOf("switch (behaviour)"));
        int depth = 0;
        int end = open;
        do {
            char at = body.charAt(end++);
            depth += at == '{' ? 1 : at == '}' ? -1 : 0;
        } while (depth > 0);
        Set<String> labels = new TreeSet<>();
        Matcher groups = LABEL.matcher(body.substring(open, end));
        while (groups.find()) {
            Matcher names = Pattern.compile("\"([^\"]*)\"").matcher(groups.group(1));
            while (names.find()) labels.add(names.group(1));
        }
        return labels;
    }
}
