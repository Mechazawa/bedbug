package at.ioexception.mcaddon.report;

import java.util.List;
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
 * @param plain   what the player is told, or null for the group's own sentence
 */
public record NoteKind(Group group, boolean noticed, String plain) {
    public enum Group {
        LOOKS("Looks", "Some things are drawn the Java way or left out."),
        SOUNDS("Sounds", "Some sounds are silent or play differently."),
        BEHAVIOUR("Behaviour", "Some things mobs, items or blocks do in Bedrock are left out."),
        WORLD("World", "Some parts of world generation are skipped or differ."),
        COMMANDS("Commands", "Some commands, or parts of them, do not work."),
        OTHER("Other", "Some other things are ignored.");

        private final String title;
        private final String sentence;

        Group(String title, String sentence) {
            this.title = title;
            this.sentence = sentence;
        }

        public String title() {
            return title;
        }
    }

    private static final NoteKind NO_EFFECT = new NoteKind(Group.OTHER, false, "Has no effect in Java.");

    private static final List<Map.Entry<Pattern, NoteKind>> RULES = List.of(
        rule("^manifest ", NO_EFFECT),
        rule("interact_button", NO_EFFECT),
        rule("^command (hud touch_controls|project)", NO_EFFECT),
        rule("texture_list\\.json", NO_EFFECT),
        rule("^(item_catalog|menu_category)", new NoteKind(Group.OTHER, true,
            "The creative menu is laid out the Java way.")),
        rule("^entity sound ", new NoteKind(Group.SOUNDS, true, "Some mob sounds are silent.")),
        rule("(?i)sound|^music|playMusic", new NoteKind(Group.SOUNDS, true, null)),
        rule("^command ", new NoteKind(Group.COMMANDS, true, null)),
        rule("^ui (hud|hud_crosshair|scoreboard)\\.", new NoteKind(Group.LOOKS, true,
            "Changes to the health bar, crosshair or sidebar are not followed. Hiding them is.")),
        rule("^(lighting|color grading|water |client biome minecraft:\\w+_identifier|biomes_client\\.json water)",
            new NoteKind(Group.LOOKS, true, "Some Vibrant Visuals settings are not drawn.")),
        rule("^geometry item_display_transforms", new NoteKind(Group.LOOKS, true,
            "An item may sit a little differently in a hand or a frame.")),
        rule("^(geometry|render controller|texture|flipbook|particle|client entity|client biome|biomes_client|fog"
            + "|color|ui |camera|Scoreboard|attachable|minecraft:geometry|minecraft:destruction_particles)",
            new NoteKind(Group.LOOKS, true, null)),
        rule("^feature", new NoteKind(Group.WORLD, true, "Some generated terrain features are skipped or differ.")),
        rule("^(biome|spawn rule|dimension|structure)", new NoteKind(Group.WORLD, true, null)),
        rule("^([A-Z]\\w*[.(]|minecraft:|loot|recipe|trade|brewing|block|filter|query|descriptor|damage cause"
            + "|transformation|spawn_entity|event response|exploration map|behaviour pack|item|entity|GameTest)",
            new NoteKind(Group.BEHAVIOUR, true, null)));

    private static final NoteKind UNKNOWN = new NoteKind(Group.OTHER, true, null);

    /** A script member the add-on's script used and this mod does not implement. */
    static final NoteKind SCRIPT_MEMBER = new NoteKind(Group.BEHAVIOUR, true,
        "Its script asks for things Bedbug does not offer, so a feature of it may do nothing.");

    /** A sound the add-on's script played that the add-on does not ship. */
    static final NoteKind MISSING_SOUND = new NoteKind(Group.SOUNDS, true,
        "Some sounds its script plays are missing from the add-on itself.");

    public static NoteKind of(String name) {
        return RULES.stream()
            .filter(rule -> rule.getKey().matcher(name).find())
            .map(Map.Entry::getValue)
            .findFirst()
            .orElse(UNKNOWN);
    }

    /** What the player reads for this kind of note. */
    public String text() {
        return plain == null ? group.sentence : plain;
    }

    private static Map.Entry<Pattern, NoteKind> rule(String pattern, NoteKind kind) {
        return Map.entry(Pattern.compile(pattern), kind);
    }
}
