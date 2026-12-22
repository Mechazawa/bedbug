package at.ioexception.mcaddon.clientgametest;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The lines the connecting screen has shown since they were last cleared. */
public final class ConnectStatuses {
    private static final List<Component> SHOWN = new CopyOnWriteArrayList<>();

    private ConnectStatuses() {
    }

    public static void add(Component status) {
        SHOWN.add(status);
    }

    static void clear() {
        SHOWN.clear();
    }

    /** The translation keys of this mod's own lines, each run of one key once. */
    static List<String> keys() {
        return SHOWN.stream()
            .map(Component::getContents)
            .filter(TranslatableContents.class::isInstance)
            .map(contents -> ((TranslatableContents) contents).getKey())
            .filter(key -> key.startsWith("mcaddon."))
            .reduce(List.<String>of(), ConnectStatuses::appended, (first, second) -> second);
    }

    private static List<String> appended(List<String> keys, String key) {
        if (!keys.isEmpty() && keys.get(keys.size() - 1).equals(key)) return keys;
        return java.util.stream.Stream.concat(keys.stream(), java.util.stream.Stream.of(key)).toList();
    }
}
