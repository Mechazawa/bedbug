package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.ServerEntityDefinition;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class EntityComponentsTest {
    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static EntityComponents components() {
        Map<String, JsonObject> groups = new LinkedHashMap<>();
        groups.put("small", json("{\"minecraft:collision_box\": {\"width\": 0.5}, \"minecraft:marker\": true}"));
        groups.put("tiny", json("{\"minecraft:collision_box\": {\"width\": 0.2}, \"minecraft:marker\": {},"
            + " \"minecraft:type_family\": {\"family\": [\"tiny\", \"mob\"]}}"));
        ServerEntityDefinition definition = new ServerEntityDefinition("tp:test", true, true, 1, 1, 10, 10,
            0.25f, 1, Set.of(), Map.of(), Map.of("minecraft:collision_box", json("{\"width\": 1}"),
                "minecraft:type_family", json("{\"family\": [\"mob\"]}")), groups,
            Map.of(), Set.of(), null);
        return new EntityComponents(definition);
    }

    @Test
    void theFirstGroupToComeOnOutranksTheTopLevelAndLaterGroups() {
        EntityComponents components = components();
        assertEquals(1, components.number("minecraft:collision_box", "width", 0));

        components.change(List.of("tiny"), List.of());
        components.change(List.of("small"), List.of());
        assertEquals(0.2, components.number("minecraft:collision_box", "width", 0), 1e-9);

        components.change(List.of(), List.of("tiny"));
        assertEquals(0.5, components.number("minecraft:collision_box", "width", 0), 1e-9);

        components.replace(group -> false);
        assertEquals(1, components.number("minecraft:collision_box", "width", 0));
    }

    @Test
    void theFamiliesFollowTheGroupsThatAreOn() {
        EntityComponents components = components();
        assertEquals(Set.of("mob"), components.families());

        components.change(List.of("tiny"), List.of());
        assertEquals(List.of("tiny", "mob"), List.copyOf(components.families()));

        components.change(List.of(), List.of("tiny"));
        assertEquals(Set.of("mob"), components.families());
    }

    @Test
    void aComponentWrittenAsAnythingButAnObjectIsPassedOver() {
        EntityComponents components = components();
        components.change(List.of("small"), List.of());
        assertNull(components.live("minecraft:marker"));

        components.change(List.of("tiny"), List.of());
        assertEquals(new JsonObject(), components.live("minecraft:marker"));
    }
}
