package at.ioexception.mcaddon.clientgametest;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.LightmapRenderState;

/** A texel of Java's light map, worked out as the game's `lightmap.fsh` draws it from the frame's state. */
final class JavaLightmap {
    private JavaLightmap() {
    }

    /** The texel at a sky and a block light level, as the eight bit sRGB the texture holds, from 0 to 1. */
    static float[] at(Minecraft client, int sky, int block) {
        LightmapRenderState state = Worlds.lightmap(client);
        float blockLevel = block / 15f;
        float blockBrightness = brightness(blockLevel) * state.blockFactor;
        float skyBrightness = brightness(sky / 15f) * state.skyFactor;
        float blockMix = 0.9f * (2 * blockLevel - 1) * (2 * blockLevel - 1);
        float[] boss = {0.7f, 0.6f, 0.6f};
        float[] colour = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            float value = Math.max(state.ambientColor.get(channel),
                state.nightVisionColor.get(channel) * state.nightVisionEffectIntensity);
            value += state.skyLightColor.get(channel) * skyBrightness;
            float tint = state.blockLightTint.get(channel);
            value += (tint + (1 - tint) * blockMix) * blockBrightness;
            value += (value * boss[channel] - value) * state.bossOverlayWorldDarkening;
            colour[channel] = Math.clamp(value - state.darknessEffectScale, 0f, 1f);
        }
        float most = Math.max(Math.max(colour[0], colour[1]), colour[2]);
        float inverted = 1 - most;
        float scaled = 1 - inverted * inverted * inverted * inverted;
        for (int channel = 0; channel < 3; channel++) {
            float lifted = most > 0 ? colour[channel] * scaled / most : 0;
            float value = colour[channel] + (lifted - colour[channel]) * state.brightness;
            colour[channel] = Math.round(value * 255) / 255f;
        }
        return colour;
    }

    /** The light the water's volume takes from all around at those levels: the texel, linear, over 4 pi. */
    static float[] ambient(Minecraft client, int sky, int block) {
        float[] texel = at(client, sky, block);
        float[] ambient = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            float value = texel[channel];
            float linear = value <= 0.04045f ? value / 12.92f : (float) Math.pow((value + 0.055) / 1.055, 2.4);
            ambient[channel] = linear / (float) (4 * Math.PI);
        }
        return ambient;
    }

    private static float brightness(float level) {
        return level / (4 - 3 * level);
    }
}
