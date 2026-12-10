package at.ioexception.mcaddon.bedrock.water;

import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.bedrock.fog.Volumetric;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import java.nio.ByteBuffer;

/**
 * The water a frame is seen through, as the water passes read it.
 *
 * A pixel's colour, taken from sRGB into linear light, is dimmed over the distance `d` the light
 * runs in the water, by `exp(-extinction * d)` per channel seen through a water surface and by the
 * volume's grey `exp(-volumeExtinction * d)` seen from within, and the light the water scatters
 * toward the eye on the way is added, before it is taken back to sRGB. That light is
 * Bedrock's: each stretch of water scatters `albedo * source` times the share of the volume's one
 * channel extinction it takes, and is dimmed by the water before it on the way to the eye. The
 * source is the sun's radiance times the phase where the sun reaches, and the sky's light from all
 * around (`water_light.glsl`). The distance stops at `reach`.
 */
public record WaterFrame(float[] extinction, float[] albedo, float volumeExtinction, float reach, Light light) {

    /** The rows the pass reads after its matrices, in std140. */
    public static final int BYTES = 5 * 4 * Float.BYTES;

    /**
     * Bedrock's `water_extinction_distance_shift`, added to the distance the scene behind the water is
     * dimmed over; its deferred lighting configuration sets 0 (`WATER_EXTINCTION_SHIFT` in
     * `water_light.glsl`).
     */
    public static final float EXTINCTION_SHIFT = 0f;

    /**
     * The sun or the moon the water is lit by.
     *
     * @param g the water's Henyey-Greenstein asymmetry
     * @param toward the unit way to the light, in world axes
     * @param radiance the light's radiance
     * @param ambient  the strength of the sky's light from all around, in the colour of
     *                 {@link SurfaceLight.Ambient#SKY} (`SurfaceLight.Ambient.volume`)
     */
    public record Light(float g, float[] toward, float[] radiance, float ambient) {
        /**
         * What a stretch of water scatters per unit of albedo toward the eye looking along the unit
         * world direction `ray`, with the sun reaching it by `visibility`, linear.
         */
        public float[] source(float[] ray, float visibility) {
            float cosine = ray[0] * toward[0] + ray[1] * toward[1] + ray[2] * toward[2];
            float phase = Volumetric.henyeyGreenstein(g, cosine);
            float[] sky = {SurfaceLight.Ambient.SKY.x, SurfaceLight.Ambient.SKY.y, SurfaceLight.Ambient.SKY.z};
            float[] source = new float[3];
            for (int channel = 0; channel < 3; channel++) {
                source[channel] = radiance[channel] * phase * visibility + sky[channel] * ambient;
            }
            return source;
        }
    }

    /**
     * The colour, in sRGB from nothing to one, of a surface `distance` blocks away seen from within this
     * water, where every stretch of the way scatters the same `source` (`Light.source`). With the eye
     * in water Bedrock's per-channel extinction leaves the scene alone (read from the Bedrock client
     * 1.26.65.1), so what lies beyond is dimmed only by the volume's grey transmittance.
     */
    public float[] seenFromWithin(float[] colour, float distance, float[] source) {
        float travelled = Math.min(distance, reach);
        float kept = (float) Math.exp(-volumeExtinction * travelled);
        return seen(colour, new float[] {kept, kept, kept}, travelled, source);
    }

    /**
     * The colour, in sRGB from nothing to one, of a surface `distance` blocks under a water surface,
     * as far as the light goes in the water, dimmed per channel by the water's extinction.
     */
    public float[] seenThroughSurface(float[] colour, float distance, float[] source) {
        float travelled = Math.min(distance, reach);
        float[] kept = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            kept[channel] = (float) Math.exp(-extinction[channel] * (travelled + EXTINCTION_SHIFT));
        }
        return seen(colour, kept, travelled, source);
    }

    private float[] seen(float[] colour, float[] kept, float travelled, float[] source) {
        float haze = 1 - (float) Math.exp(-volumeExtinction * travelled);
        float[] seen = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            float linear = Srgb.decode(colour[channel]) * kept[channel] + albedo[channel] * source[channel] * haze;
            seen[channel] = Math.clamp(Srgb.encode(linear), 0f, 1f);
        }
        return seen;
    }

    /**
     * Writes the rows after the matrices: the extinction and the reach, the albedo and the volume's
     * extinction, whether the depth buffer runs from nothing to one and the asymmetry, the way to the
     * light and the strength of the sky's light from all around, and the light's radiance.
     */
    public ByteBuffer write(ByteBuffer buffer, boolean depthZeroToOne) {
        buffer.putFloat(extinction[0]).putFloat(extinction[1]).putFloat(extinction[2]).putFloat(reach);
        buffer.putFloat(albedo[0]).putFloat(albedo[1]).putFloat(albedo[2]).putFloat(volumeExtinction);
        buffer.putFloat(depthZeroToOne ? 1 : 0).putFloat(light.g).putFloat(0).putFloat(0);
        buffer.putFloat(light.toward[0]).putFloat(light.toward[1]).putFloat(light.toward[2]).putFloat(light.ambient);
        buffer.putFloat(light.radiance[0]).putFloat(light.radiance[1]).putFloat(light.radiance[2]).putFloat(0);
        return buffer;
    }
}
