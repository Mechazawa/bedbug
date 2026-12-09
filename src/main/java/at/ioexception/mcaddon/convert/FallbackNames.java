package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.bedrock.behaviour.BlockDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.ItemDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.ServerEntityDefinition;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Names for what a pack declares and gives no text for, written under the keys Java shows.
 *
 * Without an entry Java shows the raw key, such as `item.tp.file`. The name made here comes from
 * the identifier, so `tp:iron_golem_statue` reads "Iron Golem Statue". It goes into the language
 * Java falls back to, so a translation a pack ships for any locale still wins.
 */
final class FallbackNames {
    private final Map<String, String> names = new LinkedHashMap<>();

    FallbackNames(List<ItemDefinition> items, List<BlockDefinition> blocks, List<ServerEntityDefinition> entities,
        Map<String, String> translations) {
        for (ItemDefinition item : items) {
            String named = item.displayNameKey() == null ? null
                : translations.getOrDefault(item.displayNameKey(), item.displayNameKey());
            add("item", item.identifier(), "", named);
        }
        blocks.forEach(block -> add("block", block.identifier(), "", null));
        for (ServerEntityDefinition entity : entities) {
            add("entity", entity.identifier(), "", null);
            if (entity.spawnable()) add("item", entity.identifier(), "_spawn_egg", null);
        }
    }

    /** The names to add to a locale, leaving out every key it already holds. */
    Map<String, String> missingFrom(Set<String> heldKeys) {
        Map<String, String> missing = new LinkedHashMap<>(names);
        missing.keySet().removeAll(heldKeys);
        return missing;
    }

    private void add(String kind, String identifier, String suffix, String named) {
        Names.Identifier id = Names.split(identifier, "minecraft");
        if (id.namespace().equals("minecraft")) return;

        String title = suffix.isEmpty() ? title(id.path()) : title(id.path()) + " Spawn Egg";
        names.putIfAbsent(kind + "." + id.namespace() + "." + id.path() + suffix, named == null ? title : named);
    }

    static String title(String path) {
        return Arrays.stream(path.split("[_/]+"))
            .filter(word -> !word.isEmpty())
            .map(word -> word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1))
            .collect(Collectors.joining(" "));
    }
}
