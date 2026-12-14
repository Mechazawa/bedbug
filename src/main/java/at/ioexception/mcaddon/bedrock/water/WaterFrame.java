package at.ioexception.mcaddon.bedrock.water;

/**
 * The water around the camera as the Bedbug Vibrant shader pack reads it (`water_light.glsl`): what
 * lies beyond is dimmed by the volume's grey `exp(-volumeExtinction * d)`, and each stretch of water scatters
 * `albedo * source` times the share of the volume's extinction it takes. Seen through a surface, both
 * are then dimmed by `exp(-extinction * d)` per channel, as Bedrock lays the volume over the frame
 * before its `WaterExtinction` multiply. The source is the sun's radiance times the phase where the
 * sun reaches, and the sky's light from all around. The distance stops at `reach`.
 */
public record WaterFrame(float[] extinction, float[] albedo, float volumeExtinction, float reach, Light light) {
    /**
     * The sun or the moon the water is lit by.
     *
     * @param g the water's Henyey-Greenstein asymmetry
     * @param toward the unit way to the light, in world axes
     * @param radiance the light's radiance
     * @param ambient  the sky's light from all around per channel, Bedrock's sky ambient colour at the
     *                 moment times its strength (`SurfaceLight.Ambient.scattered`)
     */
    public record Light(float g, float[] toward, float[] radiance, float[] ambient) {
    }
}
