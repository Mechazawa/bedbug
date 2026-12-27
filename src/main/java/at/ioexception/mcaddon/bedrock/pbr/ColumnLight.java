package at.ioexception.mcaddon.bedrock.pbr;

/**
 * The block light Bedrock's weather occlusion map holds for a column, read from the Bedrock client
 * 1.26.65.1 (FINDINGS-RE sections 93.1 and 115.6): the block light colour on a scale of 0 to 6, the
 * warm curve of the level for plain block light, quantised to a 6 bit intensity and a 4 bit share a
 * channel. The light a channel gives back is `6 (intensity / 63) (share / 15)`.
 *
 * @param intensity from 1 to 63
 * @param red       from 0 to 15
 * @param green     from 0 to 15
 * @param blue      from 0 to 15
 */
public record ColumnLight(int intensity, int red, int green, int blue) {
    private static final float SCALE = 6;
    private static final int MAX_INTENSITY = 63;
    private static final int MAX_SHARE = 15;

    /** The column's light for a block level from 0 to 15. */
    public static ColumnLight of(int level) {
        float[] colour = warmCurve(level / 15f);
        float most = Math.max(colour[0], Math.max(colour[1], colour[2])) / SCALE;
        int intensity = most > 1
            ? MAX_INTENSITY
            : (int) Math.ceil(MAX_INTENSITY * Math.max(most, 1f / MAX_INTENSITY));
        float step = intensity / (float) MAX_INTENSITY;
        return new ColumnLight(intensity, share(colour[0], step), share(colour[1], step), share(colour[2], step));
    }

    private static int share(float channel, float step) {
        return (int) (MAX_SHARE * Math.min(1, channel / SCALE / step));
    }

    /** `surface_block_light` of `surface.glsl`: the red is the level squared (FINDINGS-RE section 11). */
    static float[] warmCurve(float level) {
        float squared = level * level;
        return new float[] {
            squared, squared * (0.36f * squared + 0.64f), squared * (0.6f * squared * squared + 0.4f)};
    }

    /** The light the shader decodes, a channel at a time. */
    public float[] light() {
        float unit = SCALE * intensity / MAX_INTENSITY / MAX_SHARE;
        return new float[] {unit * red, unit * green, unit * blue};
    }
}
