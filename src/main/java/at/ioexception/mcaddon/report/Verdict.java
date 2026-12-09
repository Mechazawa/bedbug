package at.ioexception.mcaddon.report;

import net.minecraft.ChatFormatting;

/**
 * Whether an add-on works, in one sentence for its report and a few words for a chat line.
 *
 * @param brief the sentence's few words, in lower case
 */
public record Verdict(Level level, String sentence, String brief) {
    /** Above this many notes the verdict stops calling them small. */
    static final int SMALL = 10;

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
            if (!active) return new Verdict(Level.OFF, "Off in this world.", "off in this world");
            if (scriptStart != null && !ownContent) {
                return new Verdict(Level.BROKEN, "Does not work: its script did not start.",
                    "does not work: its script did not start");
            }
            if (scriptStart != null) {
                return new Verdict(Level.MOSTLY, "Mostly works: its script did not start.",
                    "mostly works: its script did not start");
            }
            if (scriptErrors > 0) {
                String times = scriptErrors == 1 ? "once" : scriptErrors + " times";
                return new Verdict(Level.MOSTLY, "Mostly works: its script stopped " + times + " with an error.",
                    "mostly works: script errors");
            }
            Level level = notes > 0 || newerEngine ? Level.NOTES : Level.WORKS;
            if (notes == 0) return new Verdict(level, "Works.", "works");
            String brief = "works, " + notes + (notes == 1 ? " note" : " notes");
            if (notes > SMALL) return new Verdict(level, "Works, with " + notes + " things ignored.", brief);
            return new Verdict(level, notes == 1 ? "Works. 1 small thing is ignored."
                : "Works. " + notes + " small things are ignored.", brief);
        }
    }
}
