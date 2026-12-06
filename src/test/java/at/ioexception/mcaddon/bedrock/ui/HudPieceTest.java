package at.ioexception.mcaddon.bedrock.ui;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Each way a pack's `hud_screen.json` hides one of Bedrock's own pieces, and the ways that leave it drawn. */
class HudPieceTest {
    @TempDir
    Path root;

    @Test
    void anUntouchedDisplayHidesNothing() throws IOException {
        assertEquals(Set.of(), hidden("""
            {"namespace": "hud", "tp_label": {"type": "label", "text": "hi"},
             "root_panel": {"modifications": [{"array_name": "controls", "operation": "insert_back",
               "value": [{"tp_label@hud.tp_label": {}}]}]}}
            """, null));
    }

    @Test
    void anIgnoredOrInvisibleDefinitionHidesItsPiece() throws IOException {
        assertEquals(Set.of(HudPiece.HEALTH, HudPiece.HOTBAR, HudPiece.ITEM_TEXT), hidden("""
            {"namespace": "hud",
             "heart_renderer": {"ignored": true},
             "hotbar_panel": {"visible": false},
             "item_name_text_root": {"ignored": true}}
            """, null));
    }

    @Test
    void aRemovedOrReplacedEntryHidesItsPiece() throws IOException {
        assertEquals(Set.of(HudPiece.BOSS_BAR, HudPiece.SIDEBAR, HudPiece.HUNGER), hidden("""
            {"namespace": "hud",
             "root_panel": {"modifications": [
               {"array_name": "controls", "operation": "remove", "control_name": "boss_health_panel"},
               {"array_name": "controls", "operation": "replace", "control_name": "sidebar",
                "value": [{"tp_sidebar@hud.tp_sidebar": {}}]}]},
             "tp_sidebar": {"type": "panel"},
             "centered_gui_elements_at_bottom_middle": {"modifications": [
               {"array_name": "controls", "operation": "remove", "control_name": "hunger_rend"}]}}
            """, null));
    }

    @Test
    void aRestatedListWithoutAnEntryHidesItsPiece() throws IOException {
        assertEquals(Set.of(HudPiece.ARMOR), hidden("""
            {"namespace": "hud",
             "centered_gui_elements_at_bottom_middle": {"type": "panel", "controls": [
               {"heart_rend@hud.heart_renderer": {}}, {"hunger_rend@hud.hunger_renderer": {}},
               {"horse_heart_rend_0@hud.horse_heart_renderer": {}}, {"horse_heart_rend_1@hud.horse_heart_renderer": {}},
               {"bubbles_rend_0@hud.bubbles_renderer": {}}, {"bubbles_rend_1@hud.bubbles_renderer": {}},
               {"exp_rend@hud.exp_progress_bar_and_hotbar": {}}]}}
            """, null));
    }

    @Test
    void aPieceWithTwoWaysStaysWhileOneIsLeft() throws IOException {
        assertEquals(Set.of(HudPiece.AIR_BUBBLES), hidden("""
            {"namespace": "hud",
             "full_progress_bar": {"ignored": true},
             "centered_gui_elements_at_bottom_middle": {"modifications": [
               {"array_name": "controls", "operation": "remove", "control_name": "bubbles_rend_0"},
               {"array_name": "controls", "operation": "remove", "control_name": "bubbles_rend_1"}]}}
            """, null));
    }

    @Test
    void aBindingOnTheTitleHidesAPieceWhileTheTitleSaysSo() throws IOException {
        String file = """
            {"namespace": "hud",
             "mob_effects_renderer": {"bindings": [
               {"binding_name": "#hud_title_text_string"},
               {"binding_type": "view", "target_property_name": "#visible",
                "source_property_name": "(not (#hud_title_text_string = 'calm'))"}]}}
            """;
        assertEquals(Set.of(HudPiece.STATUS_EFFECTS), hidden(file, "calm"));
        assertEquals(Set.of(), hidden(file, "busy"));
    }

    @Test
    void aKeyNamingAPieceByItsPathOrAnAlphaOfNothingHidesIt() throws IOException {
        assertEquals(Set.of(HudPiece.CHAT, HudPiece.VIGNETTE), hidden("""
            {"namespace": "hud",
             "root_panel/chat_stack/chat_panel": {"ignored": true},
             "vignette_renderer": {"alpha": 0}}
            """, null));
    }

    @Test
    void theCrosshairIsHiddenInItsOwnScreen() throws IOException {
        assertEquals(Set.of(HudPiece.CROSSHAIR), hidden("""
            {"namespace": "hud_crosshair", "cursor_renderer": {"visible": false}}
            """, null));
    }

    private Set<HudPiece> hidden(String hudScreen, String title) throws IOException {
        Path file = root.resolve("ui/hud_screen.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, hudScreen, StandardCharsets.UTF_8);
        PackManifest manifest = PackManifest.tryFrom(Json.parse("""
            {
              "header": {"uuid": "00000000-0000-0000-0000-0000000000fd", "version": [1, 0, 0]},
              "modules": [{"type": "resources", "uuid": "00000000-0000-0000-0000-0000000000fc"}]
            }
            """).getAsJsonObject());
        UiDefinitions definitions = UiDefinitions.read(List.of(new BedrockPack(root, manifest, "test")));
        HudUi ui = new HudUi(definitions, title, null, null, String::length, 9);
        return Arrays.stream(HudPiece.values()).filter(ui::hides).collect(Collectors.toSet());
    }
}
