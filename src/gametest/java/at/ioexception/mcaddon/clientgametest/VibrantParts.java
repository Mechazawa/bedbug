package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.BlockLightQuality;
import at.ioexception.mcaddon.client.render.ShadowQuality;
import at.ioexception.mcaddon.client.render.VibrantPart;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.VolumetricFogQuality;

/**
 * Turns one part of Vibrant Visuals on or off through the setting that draws it, the quality settings
 * at their highest level. The test runs start with the graphics mode on Vibrant Visuals and every part
 * off.
 */
final class VibrantParts {
    private VibrantParts() {
    }

    static void set(VibrantVisuals part, boolean on) {
        Runnable change = switch (part) {
            case COLOUR_GRADING -> () -> VibrantPart.COLOUR_GRADING.option.set(on);
            case SKY_SCATTERING -> () -> VibrantPart.SKY_SCATTERING.option.set(on);
            case WATER -> () -> VibrantPart.WATER.option.set(on);
            case PBR -> () -> VibrantPart.PBR.option.set(on);
            case VOLUMETRIC_FOG -> () -> VolumetricFogQuality.OPTION.set(on ? VolumetricFogQuality.ULTRA
                : VolumetricFogQuality.OFF);
            case SUN_SHADOWS -> () -> ShadowQuality.OPTION.set(on ? ShadowQuality.ULTRA : ShadowQuality.OFF);
            case POINT_LIGHTS -> () -> BlockLightQuality.OPTION.set(on ? BlockLightQuality.POINT_LIGHTS
                : BlockLightQuality.STANDARD);
        };
        change.run();
    }
}
