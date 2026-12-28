package at.ioexception.mcaddon.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a player is told about a gap, read from the first words of its name. */
class NoteKindTest {
    /** Every gap name the test pack reports, as `/mcaddon entities full` prints them. */
    @ParameterizedTest
    @ValueSource(strings = {
        "biome minecraft:climate snow_accumulation", "biome minecraft:overworld_height",
        "biomes_client.json water_surface_transparency", "block trait minecraft:connection",
        "client biome minecraft:ambient_sounds underwater_loop", "client biome minecraft:atmosphere_identifier",
        "command dialogue change for chosen players", "entity sound admire",
        "feature minecraft:tree_feature poplar_trunk", "feature rule placing a carver in surface_pass",
        "geometry item_display_transforms embedded",
        "minecraft:projectile lightning",
        "minecraft:rail_sensor tick_command_block_on_activate", "render controller rebuild_animation_matrices",
        "spawn rule biome tag tp_glade", "item_catalog group_identifier, several items in one square",
        "ui hud.heart_renderer changes Bedrock's own health, which Java draws itself",
        "loot function exploration_map", "Player.isJumping", "particle facing_camera_mode",
        "minecraft:durability_sensor sound_event", "recipe unlock Something", "texture mesh on a block"})
    void everyNameTheTestPackReportsHasAKindOfItsOwn(String name) {
        NoteKind kind = NoteKind.of(name);
        assertTrue(kind.group() != NoteKind.Group.OTHER || kind.plain() != null, name + " fell through to Other");
    }

    @ParameterizedTest
    @ValueSource(strings = {"manifest header.pack_scope", "manifest capability experimental_custom_ui",
        "minecraft:interact_button, which Java has nothing for",
        "command hud touch_controls, which Java has no form of",
        "command project", "resource pack textures/texture_list.json, textures/items/x is listed"})
    void whatHasNoEffectInJavaIsNotCounted(String name) {
        assertFalse(NoteKind.of(name).noticed(), name);
    }

    @Test
    void aSoundIsASoundWhateverItBelongsTo() {
        assertEquals(NoteKind.Group.SOUNDS,
            NoteKind.of("client biome minecraft:ambient_sounds underwater_loop").group());
        assertEquals(NoteKind.Group.SOUNDS, NoteKind.of("MusicOptions.fade").group());
        assertEquals("Some mob sounds are silent.", NoteKind.of("entity sound roar").text(false).english());
        assertEquals("Some sounds are silent or play differently.",
            NoteKind.of("MusicOptions.fade").text(false).english());
        assertEquals("Some other sounds are silent or play differently.",
            NoteKind.of("MusicOptions.fade").text(true).english());
    }

    @Test
    void eachGroupSaysWhatThePlayerNotices() {
        assertEquals(NoteKind.Group.LOOKS, NoteKind.of("render controller rebuild_animation_matrices").group());
        assertEquals(NoteKind.Group.WORLD, NoteKind.of("spawn rule biome tag tp_glade").group());
        assertEquals(NoteKind.Group.COMMANDS, NoteKind.of("command dialogue change for chosen players").group());
        assertEquals(NoteKind.Group.BEHAVIOUR, NoteKind.of("minecraft:projectile lightning").group());
        assertEquals(NoteKind.Group.OTHER, NoteKind.of("something no rule names").group());
    }
}
