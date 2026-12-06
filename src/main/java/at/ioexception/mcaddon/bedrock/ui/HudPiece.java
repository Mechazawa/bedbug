package at.ioexception.mcaddon.bedrock.ui;

import at.ioexception.mcaddon.bedrock.hud.HudElement;

import java.util.Arrays;
import java.util.List;

/**
 * A piece of the heads-up display Java draws, and the way to it through Bedrock's own `hud_screen.json`.
 *
 * Each way is the chain of entries from a control a pack can name down to the piece, written
 * `container>entry>entry`. An entry is a child's key as Bedrock writes it, `name@definition`, a bare
 * `name` for a panel written inline, or `@definition` alone for a control a factory makes. The ways
 * follow the desktop layout, which is the one a Java client stands for. A piece with several ways is
 * hidden only when a pack hides it on all of them, because Java draws it as one thing.
 */
public enum HudPiece {
    HOTBAR(HudElement.HOTBAR, "hud.root_panel>" + Bottom.EXP + ">resizing_xp_bar_with_hotbar>hotbar@hotbar_chooser"
        + ">desktop_hotbar@hotbar_panel>hotbar_grid@hud.hotbar_grid"),
    PROGRESS_BAR(HudElement.PROGRESS_BAR,
        "hud.root_panel>" + Bottom.EXP + ">resizing_xp_bar_with_hotbar>full_progress_bar@full_progress_bar",
        "hud.root_panel>" + Bottom.EXP + ">resizing_xp_bar_with_hotbar>empty_progress_bar@empty_progress_bar"),
    HEALTH(HudElement.HEALTH, "hud.root_panel>" + Bottom.PANEL + ">heart_rend@heart_renderer"),
    HORSE_HEALTH(HudElement.HORSE_HEALTH, "hud.root_panel>" + Bottom.PANEL + ">horse_heart_rend_0@horse_heart_renderer",
        "hud.root_panel>" + Bottom.PANEL + ">horse_heart_rend_1@horse_heart_renderer"),
    ARMOR(HudElement.ARMOR, "hud.root_panel>" + Bottom.PANEL + ">armor_rend@armor_renderer"),
    HUNGER(HudElement.HUNGER, "hud.root_panel>" + Bottom.PANEL + ">hunger_rend@hunger_renderer"),
    AIR_BUBBLES(HudElement.AIR_BUBBLES, "hud.root_panel>" + Bottom.PANEL + ">bubbles_rend_0@bubbles_renderer",
        "hud.root_panel>" + Bottom.PANEL + ">bubbles_rend_1@bubbles_renderer"),
    STATUS_EFFECTS(HudElement.STATUS_EFFECTS, "hud.root_panel>mob_effects_renderer@mob_effects_renderer"),
    PAPERDOLL(HudElement.PAPERDOLL,
        "hud.root_panel>centered_gui_elements@centered_gui_elements>hud_player_rend_desktop@hud_player_renderer"),
    ITEM_TEXT(HudElement.ITEM_TEXT,
        "hud.root_panel>" + Bottom.EXP + ">@hud.item_name_text>@hud.item_name_text_root"),
    CROSSHAIR(HudElement.CROSSHAIR, "hud_crosshair.hud_crosshair_screen>cursor@hud_crosshair.cursor_renderer"),
    BOSS_BAR(null, "hud.root_panel>boss_health_panel>boss_hud_panel>boss_health_grid@boss_health_grid"),
    SIDEBAR(null, "hud.root_panel>sidebar@scoreboard.scoreboard_sidebar"),
    CHAT(null, "hud.root_panel>chat_stack>chat_panel@hud.chat_panel"),
    VIGNETTE(null, "hud.root_panel>vignette_rend@vignette_renderer"),
    PLAYER_POSITION(null, "hud.root_panel>chat_stack>player_position@hud.player_position"),
    DAYS_PLAYED(null, "hud.root_panel>chat_stack>number_of_days_played@hud.number_of_days_played");

    private final HudElement element;
    private final List<List<String>> ways;

    HudPiece(HudElement element, String... ways) {
        this.element = element;
        this.ways = Arrays.stream(ways).map(way -> List.of(way.split(">"))).toList();
    }

    /** The piece `/hud` names by `element`, or null for one Java never draws. */
    public static HudPiece of(HudElement element) {
        return Arrays.stream(values()).filter(piece -> piece.element == element).findFirst().orElse(null);
    }

    /** Each way to the piece: the control a pack can name first, then the entries down to the piece. */
    public List<List<String>> ways() {
        return ways;
    }

    /** The definitions of Bedrock's that draw the piece itself, the last named on each way, qualified. */
    public java.util.Set<String> definitions() {
        return ways.stream().map(way -> {
            String last = way.get(way.size() - 1);
            String reference = last.substring(last.indexOf('@') + 1);
            return reference.contains(".") ? reference : way.get(0).substring(0, way.get(0).indexOf('.') + 1)
                + reference;
        }).collect(java.util.stream.Collectors.toSet());
    }

    private static final class Bottom {
        static final String PANEL = "centered_gui_elements_at_bottom_middle@centered_gui_elements_at_bottom_middle";
        static final String EXP = PANEL + ">exp_rend@exp_progress_bar_and_hotbar";
    }
}
