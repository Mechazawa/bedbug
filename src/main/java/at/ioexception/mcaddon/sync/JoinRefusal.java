package at.ioexception.mcaddon.sync;

import at.ioexception.mcaddon.util.LangText;
import net.minecraft.ChatFormatting;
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

    /**
     * The translated form of `received` under a line saying that Bedbug refused the join, or empty when
     * it is not the reason this client sent. Java puts its own "Connection Lost" over the reason, which
     * reads as a network fault without that line.
     */
    public static Optional<Component> translated(Component received) {
        LangText reason = expected;
        if (reason == null || !reason.english().equals(received.getString())) return Optional.empty();
        return Optional.of(LangText.of("mcaddon.join.refused").component().withStyle(ChatFormatting.YELLOW)
            .append("\n\n")
            .append(reason.component().withStyle(ChatFormatting.WHITE)));
    }
}
