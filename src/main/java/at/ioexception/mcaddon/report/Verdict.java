package at.ioexception.mcaddon.report;

import at.ioexception.mcaddon.util.LangText;
import com.google.gson.annotations.SerializedName;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Whether an add-on works, in one sentence for its report and a few words for a chat line, and how
 * many differences from Bedrock a player could notice, which a working add-on shows after it in grey.
 *
 * @param brief       the sentence's few words, in lower case
 * @param differences how many differences from Bedrock it counts, nothing unless the add-on works
 */
public record Verdict(Level level, LangText sentence, LangText brief, int differences) {
    /** Above this many differences the verdict stops calling them small. */
    static final int SMALL = 10;
    private static final String KEY = "mcaddon.report.verdict.";

    public enum Level {
        WORKS(ChatFormatting.GREEN, 0xFF55FF55),
        /**
         * Works, made for a Bedrock newer than this mod follows. The report crosses the network as JSON,
         * and builds of one protocol send this level under the name NOTES.
         */
        @SerializedName("NOTES")
        CAUTION(ChatFormatting.YELLOW, 0xFFFFFF55),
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

    /** The count of differences as a sentence, such as "4 small differences from Bedrock.", or null for none. */
    public LangText differencesSentence() {
        if (differences == 0) return null;
        if (differences > SMALL) return LangText.of(KEY + "many", differences);
        return LangText.of(KEY + (differences == 1 ? "difference" : "differences"), differences);
    }

    /** The count of differences in a few words, such as "4 differences", or null for none. */
    public LangText differencesBrief() {
        if (differences == 0) return null;
        return LangText.of(KEY + (differences == 1 ? "difference.brief" : "differences.brief"), differences);
    }

    /** The sentence and the count of differences after it, in English. */
    public String english() {
        LangText count = differencesSentence();
        return count == null ? sentence.english() : sentence.english() + " " + count.english();
    }

    /** The few words and the count of differences after them, in English. */
    public String briefEnglish() {
        LangText count = differencesBrief();
        return count == null ? brief.english() : brief.english() + ", " + count.english();
    }

    /** The few words in the level's colour, and the count of differences after them in grey. */
    public MutableComponent chat() {
        MutableComponent line = brief.component().withStyle(level.chat());
        LangText count = differencesBrief();
        if (count == null) return line;
        return line.append(Component.literal(", ").append(count.component()).withStyle(ChatFormatting.GRAY));
    }

    /**
     * What the verdict is decided from.
     *
     * @param differences  how many different things a player could notice work otherwise than in Bedrock
     * @param scriptStart  why the add-on's script did not start, or null when it started or has none
     * @param scriptErrors how many times its script stopped with an error
     * @param ownContent   whether it adds entities, items or blocks of its own
     * @param newerEngine  whether it is made for a Bedrock newer than this mod follows
     */
    public record Facts(boolean active, int differences, String scriptStart, int scriptErrors, boolean ownContent,
        boolean newerEngine) {

        /** The worst thing these facts say, which alone names the reason. */
        public Verdict verdict() {
            if (!active) return of(Level.OFF, "off", 0);
            if (scriptStart != null && !ownContent) return of(Level.BROKEN, "script_broken", 0);
            if (scriptStart != null) return of(Level.MOSTLY, "script_missing", 0);
            if (scriptErrors > 0) {
                LangText sentence = scriptErrors == 1 ? LangText.of(KEY + "errors_once")
                    : LangText.of(KEY + "errors_many", scriptErrors);
                return new Verdict(Level.MOSTLY, sentence, LangText.of(KEY + "errors.brief"), 0);
            }
            return of(newerEngine ? Level.CAUTION : Level.WORKS, "works", differences);
        }

        private static Verdict of(Level level, String name, int differences) {
            return new Verdict(level, LangText.of(KEY + name), LangText.of(KEY + name + ".brief"), differences);
        }
    }
}
