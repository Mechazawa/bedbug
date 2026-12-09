package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.bedrock.behaviour.ItemDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FallbackNamesTest {
    @Test
    void aNameIsMadeFromTheIdentifierPath() {
        assertEquals("Iron Golem Statue", FallbackNames.title("iron_golem_statue"));
        assertEquals("File", FallbackNames.title("file"));
    }

    @Test
    void anItemWithNoTextGetsAnIdentifierNameAndATranslatedOneKeepsItsTranslation() {
        ItemDefinition plain = new ItemDefinition("tp:file", null, null, 64, Map.of());
        ItemDefinition keyed = new ItemDefinition("tp:rasp", null, "item.tp:rasp.name", 64, Map.of());
        FallbackNames names = new FallbackNames(List.of(plain, keyed), List.of(), List.of(),
            Map.of("item.tp:rasp.name", "Coarse Rasp"));

        Map<String, String> missing = names.missingFrom(Set.of());
        assertEquals("File", missing.get("item.tp.file"));
        assertEquals("Coarse Rasp", missing.get("item.tp.rasp"));
    }

    @Test
    void aKeyTheLocaleHoldsIsLeftAlone() {
        ItemDefinition plain = new ItemDefinition("tp:file", null, null, 64, Map.of());
        FallbackNames names = new FallbackNames(List.of(plain), List.of(), List.of(), Map.of());

        assertEquals(Map.of(), names.missingFrom(Set.of("item.tp.file")));
    }

    @Test
    void theGamesOwnContentGetsNoName() {
        ItemDefinition vanilla = new ItemDefinition("minecraft:stick", null, null, 64, Map.of());
        assertEquals(Map.of(), new FallbackNames(List.of(vanilla), List.of(), List.of(), Map.of())
            .missingFrom(Set.of()));
    }
}
