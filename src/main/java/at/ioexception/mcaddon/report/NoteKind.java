package at.ioexception.mcaddon.report;

import at.ioexception.mcaddon.util.LangText;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What a gap name is about, as a player would notice it, and what to tell them about it.
 *
 * Gap names are written at many places in the mod, so they are read here by their first words, the
 * first matching rule deciding. A name no rule matches is a counted note in {@link Group#OTHER}.
 *
 * @param noticed whether a player could notice the gap at all. A manifest field Java has no use for
 *                is not, and is not counted.
 * @param plain   the name of what the player is told, or null for the group's own sentence
 */
public record NoteKind(Group group, boolean noticed, String plain) {
    private static final String KEY = "mcaddon.report.";

    public enum Group {
        LOOKS, SOUNDS, BEHAVIOUR, WORLD, COMMANDS, OTHER;

        public LangText title() {
            return LangText.of(KEY + "group." + name().toLowerCase(Locale.ROOT));
        }

        private LangText sentence(boolean besideOthers) {
            return LangText.of(KEY + "group." + name().toLowerCase(Locale.ROOT) + ".sentence"
                + (besideOthers ? ".other" : ""));
        }
    }

    private static final NoteKind NO_EFFECT = new NoteKind(Group.OTHER, false, "no_effect");

    private static final List<Map.Entry<Pattern, NoteKind>> RULES = List.of(
        rule("^manifest ", NO_EFFECT),
        rule("interact_button", NO_EFFECT),
        rule("^command (hud touch_controls|project)", NO_EFFECT),
        rule("texture_list\\.json", NO_EFFECT),
        rule("^(item_catalog|menu_category)", new NoteKind(Group.OTHER, true,
            "creative_menu")),
        rule("^entity sound ", new NoteKind(Group.SOUNDS, true, "mob_sounds")),
        rule("(?i)sound|^music|playMusic", new NoteKind(Group.SOUNDS, true, null)),
        rule("^command ", new NoteKind(Group.COMMANDS, true, null)),
        rule("^ui (hud|hud_crosshair|scoreboard)\\.", new NoteKind(Group.LOOKS, true,
            "hud")),
        rule("^(lighting|color grading|water |client biome minecraft:\\w+_identifier|biomes_client\\.json water)",
            new NoteKind(Group.LOOKS, true, "vibrant")),
        rule("^geometry item_display_transforms", new NoteKind(Group.LOOKS, true,
            "item_display")),
        rule("^(geometry|render controller|texture|flipbook|particle|client entity|client biome|biomes_client|fog"
            + "|color|ui |camera|Scoreboard|attachable|minecraft:geometry|minecraft:destruction_particles)",
            new NoteKind(Group.LOOKS, true, null)),
        rule("^feature", new NoteKind(Group.WORLD, true, "features")),
        rule("^(biome|spawn rule|dimension|structure)", new NoteKind(Group.WORLD, true, null)),
        rule("^([A-Z]\\w*[.(]|minecraft:|loot|recipe|trade|brewing|block|filter|query|descriptor|damage cause"
            + "|transformation|spawn_entity|event response|exploration map|behaviour pack|item|entity|GameTest)",
            new NoteKind(Group.BEHAVIOUR, true, null)));

    private static final NoteKind UNKNOWN = new NoteKind(Group.OTHER, true, null);

    /** A script member the add-on's script used and this mod does not implement. */
    static final NoteKind SCRIPT_MEMBER = new NoteKind(Group.BEHAVIOUR, true,
        "script_member");

    /** A sound the add-on's script played that the add-on does not ship. */
    static final NoteKind MISSING_SOUND = new NoteKind(Group.SOUNDS, true,
        "missing_sound");

    public static NoteKind of(String name) {
        return RULES.stream()
            .filter(rule -> rule.getKey().matcher(name).find())
            .map(Map.Entry::getValue)
            .findFirst()
            .orElse(UNKNOWN);
    }

    /**
     * What the player reads for this kind of note. The group's own sentence speaks of the group's other
     * things where the group also holds a note with a name of its own.
     */
    public LangText text(boolean besideNamed) {
        return plain == null ? group.sentence(besideNamed) : LangText.of(KEY + "note." + plain);
    }

    private static Map.Entry<Pattern, NoteKind> rule(String pattern, NoteKind kind) {
        return Map.entry(Pattern.compile(pattern), kind);
    }
}
