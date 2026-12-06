package at.ioexception.mcaddon.bedrock.water;

import java.nio.ByteBuffer;

/**
 * The water a frame is seen through, as the water pass reads it.
 *
 * A pixel's colour, taken from sRGB into linear light, is dimmed by `exp(-extinction * d)` per
 * channel over the distance `d` from the eye to the surface the pixel shows, and the water's own
 * scattered light `scattered * (1 - exp(-volumeExtinction * d))` is added, before it is taken back
 * to sRGB. That is single scattering of an even light in an even medium, integrated along the view
 * ray. The distance stops at `reach`. `water_medium.glsl` is the same arithmetic.
 *
 * @param scattered the light the water scatters toward the eye once it fills the whole view
 */
public record WaterFrame(float[] extinction, float[] scattered, float volumeExtinction, float reach) {

    /** The three rows the pass reads after the inverse projection, in std140. */
    public static final int BYTES = 3 * 4 * Float.BYTES;

    /** The colour, in sRGB from nothing to one, of a surface `distance` blocks away through this water. */
    public float[] seen(float[] colour, float distance) {
        float travelled = Math.min(distance, reach);
        float haze = 1 - (float) Math.exp(-volumeExtinction * travelled);
        float[] seen = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            float linear = decode(colour[channel]) * (float) Math.exp(-extinction[channel] * travelled)
                + scattered[channel] * haze;
            seen[channel] = Math.clamp(encode(linear), 0f, 1f);
        }
        return seen;
    }

    /**
     * Writes the rows after the matrix: the extinction and the reach, the scattered light and the
     * volume's extinction, and whether the depth buffer runs from nothing to one.
     */
    public ByteBuffer write(ByteBuffer buffer, boolean depthZeroToOne) {
        buffer.putFloat(extinction[0]).putFloat(extinction[1]).putFloat(extinction[2]).putFloat(reach);
        buffer.putFloat(scattered[0]).putFloat(scattered[1]).putFloat(scattered[2]).putFloat(volumeExtinction);
        buffer.putFloat(depthZeroToOne ? 1 : 0).putFloat(0).putFloat(0).putFloat(0);
        return buffer;
    }

    static float decode(float value) {
        return value <= 0.04045f ? value / 12.92f : (float) Math.pow((value + 0.055) / 1.055, 2.4);
    }

    static float encode(float value) {
        return value <= 0.0031308f ? value * 12.92f : (float) (Math.pow(Math.abs(value), 1 / 2.4) * 1.055 - 0.055);
    }
}
