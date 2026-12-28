package at.ioexception.mcaddon.client.render;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

/** An `options.txt` written with one switch per Vibrant Visuals part, read as today's settings. */
class LegacyVibrantOptionsTest {
    private static CompoundTag saved(String... pairs) {
        CompoundTag options = new CompoundTag();
        for (int i = 0; i < pairs.length; i += 2) options.putString(pairs[i], pairs[i + 1]);
        return options;
    }

    @Test
    void partsThatWereOnBecomeVibrantVisualsAtTheLevelTheyDrewAt() {
        CompoundTag options = LegacyVibrantOptions.migrate(saved("mcaddon.colourGrading", "true",
            "mcaddon.skyScattering", "false", "mcaddon.water", "false", "mcaddon.pbr", "false",
            "mcaddon.sunShadows", "true", "mcaddon.volumetricFog", "false", "mcaddon.pointLights", "true",
            "mcaddon.reflections", "\"screen_space\""));
        assertEquals("\"vibrant_visuals\"", options.getStringOr("mcaddon.graphicsMode", ""));
        assertEquals("\"ultra\"", options.getStringOr("mcaddon.shadowQuality", ""));
        assertEquals("\"off\"", options.getStringOr("mcaddon.volumetricFogQuality", ""));
        assertEquals("\"ultra\"", options.getStringOr("mcaddon.reflections", ""));
        assertEquals("\"point_lights\"", options.getStringOr("mcaddon.blockLightQuality", ""));
        assertEquals("\"custom\"", options.getStringOr("mcaddon.preferences", ""));
        assertEquals("false", options.getStringOr("mcaddon.skyScattering", ""));
        assertFalse(options.contains("mcaddon.sunShadows"));
    }

    @Test
    void aFileThatUsedNoPartStaysClassicWithItsAdvancedPartsAtTheirDefault() {
        CompoundTag options = LegacyVibrantOptions.migrate(saved("mcaddon.colourGrading", "false",
            "mcaddon.water", "false", "mcaddon.sunShadows", "false", "mcaddon.volumetricFog", "false",
            "mcaddon.pointLights", "false", "mcaddon.reflections", "\"off\""));
        assertEquals("\"classic\"", options.getStringOr("mcaddon.graphicsMode", ""));
        assertFalse(options.contains("mcaddon.colourGrading"));
        assertFalse(options.contains("mcaddon.water"));
        for (String today : List.of("preferences", "shadowQuality", "volumetricFogQuality", "reflections",
            "blockLightQuality", "sunShadows")) {
            assertFalse(options.contains("mcaddon." + today), "The unused file keeps mcaddon." + today + ".");
        }
    }

    @Test
    void everyPartOnIsTheVisualsPreset() {
        CompoundTag options = LegacyVibrantOptions.migrate(saved("mcaddon.sunShadows", "true",
            "mcaddon.volumetricFog", "true", "mcaddon.reflections", "\"screen_space\""));
        assertEquals("\"visuals\"", options.getStringOr("mcaddon.preferences", ""));
    }

    @Test
    void aFileWithTodaysSettingsIsLeftAlone() {
        CompoundTag today = saved("mcaddon.graphicsMode", "\"classic\"", "mcaddon.reflections", "\"ultra\"");
        CompoundTag copy = today.copy();
        assertSame(today, LegacyVibrantOptions.migrate(today));
        assertEquals(copy, today);
    }
}
