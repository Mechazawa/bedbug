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

    /** Whether lines of these translation keys were shown in this order, whatever came between. */
    static boolean inOrder(List<String> keys) {
        int found = 0;
        for (Component status : SHOWN) {
            if (found < keys.size() && status.getContents() instanceof TranslatableContents contents
                && contents.getKey().equals(keys.get(found))) {
                found++;
            }
        }
        return found == keys.size();
    }

    static List<Component> shown() {
        return List.copyOf(SHOWN);
    }
}
