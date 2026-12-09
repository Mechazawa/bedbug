package at.ioexception.mcaddon.bedrock.water;

import java.nio.ByteBuffer;

/**
 * The water a frame is seen through, as the water passes read it.
 *
 * A pixel's colour, taken from sRGB into linear light, is dimmed by `exp(-extinction * d)` per
 * channel over the distance `d` from the eye to the surface the pixel shows, and the light the water
 * scatters toward the eye on the way is added, before it is taken back to sRGB. That light is
 * Bedrock's: each stretch of water scatters `albedo * source` times the share of the volume's one
 * channel extinction it takes, and is dimmed by the water before it on the way to the eye. The
 * source is the sun's radiance times the phase where the sun reaches, and the ambient light of the
 * place (`water_light.glsl`). The distance stops at `reach`.
 */
public record WaterFrame(float[] extinction, float[] albedo, float volumeExtinction, float reach, Light light) {

    /** The rows the pass reads after its matrices, in std140. */
    public static final int BYTES = 5 * 4 * Float.BYTES;

    /**
     * The sun or the moon the water is lit by.
     *
     * @param g the water's Henyey-Greenstein asymmetry
     * @param toward the unit way to the light, in world axes
     * @param radiance the light's radiance, pi times Java's sky light colour
     */
    public record Light(float g, float[] toward, float[] radiance) {
        /**
         * What a stretch of water scatters per unit of albedo toward the eye looking along the unit
         * world direction `ray`, with the sun reaching it by `visibility` and `ambient` the light from
         * all around, linear.
         */
        public float[] source(float[] ray, float visibility, float[] ambient) {
            float cosine = ray[0] * toward[0] + ray[1] * toward[1] + ray[2] * toward[2];
            float denominator = 1 + g * g - 2 * g * cosine;
            float phase = (float) ((1 - g * g) / (4 * Math.PI * denominator * Math.sqrt(denominator)));
            float[] source = new float[3];
            for (int channel = 0; channel < 3; channel++) {
                source[channel] = radiance[channel] * phase * visibility + ambient[channel];
            }
            return source;
        }
    }

    /**
     * The colour, in sRGB from nothing to one, of a surface `distance` blocks away through this water,
     * where every stretch of the way scatters the same `source` (`Light.source`).
     */
    public float[] seen(float[] colour, float distance, float[] source) {
        float travelled = Math.min(distance, reach);
        float haze = 1 - (float) Math.exp(-volumeExtinction * travelled);
        float[] seen = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            float linear = decode(colour[channel]) * (float) Math.exp(-extinction[channel] * travelled)
                + albedo[channel] * source[channel] * haze;
            seen[channel] = Math.clamp(encode(linear), 0f, 1f);
        }
        return seen;
    }

    /**
     * Writes the rows after the matrices: the extinction and the reach, the albedo and the volume's
     * extinction, whether the depth buffer runs from nothing to one and the asymmetry, the way to the
     * light, and its radiance.
     */
    public ByteBuffer write(ByteBuffer buffer, boolean depthZeroToOne) {
        buffer.putFloat(extinction[0]).putFloat(extinction[1]).putFloat(extinction[2]).putFloat(reach);
        buffer.putFloat(albedo[0]).putFloat(albedo[1]).putFloat(albedo[2]).putFloat(volumeExtinction);
        buffer.putFloat(depthZeroToOne ? 1 : 0).putFloat(light.g).putFloat(0).putFloat(0);
        buffer.putFloat(light.toward[0]).putFloat(light.toward[1]).putFloat(light.toward[2]).putFloat(0);
        buffer.putFloat(light.radiance[0]).putFloat(light.radiance[1]).putFloat(light.radiance[2]).putFloat(0);
        return buffer;
    }

    static float decode(float value) {
        return value <= 0.04045f ? value / 12.92f : (float) Math.pow((value + 0.055) / 1.055, 2.4);
    }

    static float encode(float value) {
        return value <= 0.0031308f ? value * 12.92f : (float) (Math.pow(Math.abs(value), 1 / 2.4) * 1.055 - 0.055);
    }
}
