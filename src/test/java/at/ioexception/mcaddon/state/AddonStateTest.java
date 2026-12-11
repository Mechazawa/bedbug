package at.ioexception.mcaddon.state;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AddonStateTest {
    private static final UUID GONE = UUID.randomUUID();
    private static final UUID BACK = UUID.randomUUID();
    private static final UUID STAYING = UUID.randomUUID();

    @TempDir
    Path folder;

    @Test
    void anEntityThatLeftIsForgottenUnlessItIsInTheWorldAgain() {
        AddonState state = AddonState.load(folder.resolve("state.json"));
        Set.of(GONE, BACK, STAYING).forEach(entity -> {
            state.setProperty(entity, "tp:mood", "calm");
            state.setDynamicProperty(entity, "tp:visits", 2.0);
        });
        state.left(GONE);
        state.left(BACK);

        state.forgetLeft(BACK::equals);

        assertTrue(state.properties(GONE).isEmpty());
        assertTrue(state.dynamicPropertyNames(GONE).isEmpty());
        assertEquals("calm", state.property(BACK, "tp:mood"));
        assertEquals("calm", state.property(STAYING, "tp:mood"));

        state.forgetLeft(entity -> false);
        assertEquals("calm", state.property(BACK, "tp:mood"));
    }

    @Test
    void propertiesMadeOnlyOfWhatIsWrittenOnLoadAreDroppedFromTheFile() {
        Path file = folder.resolve("state.json");
        AddonState state = AddonState.load(file);
        state.setProperty(GONE, "is_baby", false);
        state.setProperty(GONE, "family.mob", true);
        state.setProperty(STAYING, "is_baby", false);
        state.setProperty(STAYING, "group.saddled", true);
        state.save();

        AddonState read = AddonState.load(file);
        read.forgetPropertiesMadeOf(name -> name.equals("is_baby") || name.startsWith("family."));
        read.save();

        AddonState again = AddonState.load(file);
        assertTrue(again.properties(GONE).isEmpty());
        assertEquals(true, again.property(STAYING, "group.saddled"));
        assertEquals(false, again.property(STAYING, "is_baby"));
    }
}
