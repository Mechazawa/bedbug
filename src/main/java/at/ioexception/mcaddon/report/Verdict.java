package at.ioexception.mcaddon.report;

import at.ioexception.mcaddon.util.LangText;
import net.minecraft.ChatFormatting;

/**
 * Whether an add-on works, in one sentence for its report and a few words for a chat line.
 *
 * @param brief the sentence's few words, in lower case
 */
public record Verdict(Level level, LangText sentence, LangText brief) {
    /** Above this many notes the verdict stops calling them small. */
    static final int SMALL = 10;
    private static final String KEY = "mcaddon.report.verdict.";

    public enum Level {
        WORKS(ChatFormatting.GREEN, 0xFF55FF55),
        NOTES(ChatFormatting.YELLOW, 0xFFFFFF55),
        MOSTLY(ChatFormatting.GOLD, 0xFFFFAA00),
        BROKEN(ChatFormatting.RED, 0xFFFF5555),
        OFF(ChatFormatting.GRAY, 0xFFAAAAAA);

        private final ChatFormatting chat;
        private final int colour;

        Level(ChatFormatting chat, int colour) {
            this.chat = chat;
            this.colour = colour;
        }

        public ChatFormatting chat() {
            return chat;
        }

        /** The colour as ARGB, for a screen. */
        public int colour() {
            return colour;
        }
    }

    /**
     * What the verdict is decided from.
     *
     * @param notes        how many different things a player could notice are ignored
     * @param scriptStart  why the add-on's script did not start, or null when it started or has none
     * @param scriptErrors how many times its script stopped with an error
     * @param ownContent   whether it adds entities, items or blocks of its own
     * @param newerEngine  whether it is made for a Bedrock newer than this mod follows
     */
    public record Facts(boolean active, int notes, String scriptStart, int scriptErrors, boolean ownContent,
        boolean newerEngine) {

        /** The worst thing these facts say, which alone names the reason. */
        public Verdict verdict() {
            if (!active) return of(Level.OFF, "off");
            if (scriptStart != null && !ownContent) return of(Level.BROKEN, "script_broken");
            if (scriptStart != null) return of(Level.MOSTLY, "script_missing");
            if (scriptErrors > 0) {
                LangText sentence = scriptErrors == 1 ? LangText.of(KEY + "errors_once")
                    : LangText.of(KEY + "errors_many", scriptErrors);
                return new Verdict(Level.MOSTLY, sentence, LangText.of(KEY + "errors.brief"));
            }
            Level level = notes > 0 || newerEngine ? Level.NOTES : Level.WORKS;
            if (notes == 0) return of(level, "works");
            LangText brief = notes == 1 ? LangText.of(KEY + "note.brief", notes)
                : LangText.of(KEY + "notes.brief", notes);
            if (notes > SMALL) return new Verdict(level, LangText.of(KEY + "many", notes), brief);
            return new Verdict(level, LangText.of(KEY + (notes == 1 ? "note" : "notes"), notes), brief);
        }

        private static Verdict of(Level level, String name) {
            return new Verdict(level, LangText.of(KEY + name), LangText.of(KEY + name + ".brief"));
        }
    }
}
