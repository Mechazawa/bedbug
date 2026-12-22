package at.ioexception.mcaddon.sync;

import at.ioexception.mcaddon.util.LangText;
import net.minecraft.network.chat.Component;

import java.util.Optional;

/**
 * Why this client last turned a server down.
 *
 * A client sends the server its reason in English, which every server can show and log, and the server
 * ends the connection with that text. Matching it here gives the player the same reason in their own
 * language, whatever version the server runs.
 */
public final class JoinRefusal {
    private static volatile LangText expected;

    private JoinRefusal() {
    }

    public static void expect(LangText reason) {
        expected = reason;
    }

    /** The translated form of `received`, or empty when it is not the reason this client sent. */
    public static Optional<Component> translated(Component received) {
        LangText reason = expected;
        return reason != null && reason.english().equals(received.getString())
            ? Optional.of(reason.component())
            : Optional.empty();
    }
}
