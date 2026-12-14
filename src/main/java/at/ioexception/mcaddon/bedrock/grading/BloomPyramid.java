package at.ioexception.mcaddon.bedrock.grading;

import at.ioexception.mcaddon.bedrock.Srgb;

/**
 * Bedrock's bloom pyramid over a finished frame (FINDINGS-RE section 48.4, from a RenderDoc capture of
 * 1.26.65.1), which its local exposure reads too.
 *
 * The scene light is taken down through {@link EngineValues#BLOOM_LEVELS} levels, the first at half the
 * frame, each texel half the level above at its middle and an eighth of each of four diagonal taps three
 * texels of that level off. On the way up each level but the last adds the level below it through the up
 * filter: 0.166 of four diagonal taps a texel of the lower level off and 0.083 of four diagonal taps two
 * texels off, with no tap at the middle (section 51.1). The grade adds
 * {@link EngineValues#BLOOM_INTENSITY} of level one through the up filter once more after the local
 * exposure, so a flat field gains 0.02 (0.996 + ... + 0.996^6), 11.8 %.
 *
 * Every read is linear between the four nearest texels, clamped to the edge. `bloom.glsl` and the passes
 * beside it are the same arithmetic.
 */
public final class BloomPyramid {
    private static final float CENTRE = 0.5f;
    private static final float DIAGONAL = 0.125f;
    private static final float DOWN_REACH = 3;
    private static final float UP_NEAR = 0.166f;
    private static final float UP_FAR = 0.083f;

    /** The frame's channels as the grade reads them, three floats a pixel. */
    private final Level frame;
    /** The levels as the way down draws them, from half the frame. */
    private final Level[] down = new Level[EngineValues.BLOOM_LEVELS];
    /** The first level as the way up leaves it. */
    private final Level up;

    /** One level: its scene light, three floats a texel, row by row from the top. */
    public record Level(int width, int height, float[] light) {
        static Level sized(int width, int height) {
            return new Level(width, height, new float[width * height * 3]);
        }

        /** The scene light at `u`, `v` (0 to 1, from the top left). */
        public float[] at(float u, float v) {
            float atX = u * width - 0.5f;
            float atY = v * height - 0.5f;
            int left = (int) Math.floor(atX);
            int top = (int) Math.floor(atY);
            float across = atX - left;
            float down = atY - top;
            float[] value = new float[3];
            for (int y = 0; y <= 1; y++) {
                for (int x = 0; x <= 1; x++) {
                    float weight = (x == 1 ? across : 1 - across) * (y == 1 ? down : 1 - down);
                    int index = texel(left + x, top + y);
                    for (int channel = 0; channel < 3; channel++) {
                        value[channel] += weight * light[index + channel];
                    }
                }
            }
            return value;
        }

        /** The first of a texel's three floats, the texel clamped to the level. */
        int texel(int x, int y) {
            return (Math.clamp(y, 0, height - 1) * width + Math.clamp(x, 0, width - 1)) * 3;
        }

        public float luminance(int x, int y) {
            int index = texel(x, y);
            return AutoExposure.luminance(new float[] {light[index], light[index + 1], light[index + 2]});
        }

        /** The up filter over this level at `u`, `v`. */
        float[] upFiltered(float u, float v) {
            float stepX = 1f / width;
            float stepY = 1f / height;
            float[] sum = new float[3];
            int[][] near = {{-1, -1}, {1, -1}, {-1, 1}, {1, 1}};
            int[][] far = {{-2, -2}, {2, -2}, {-2, 2}, {2, 2}};
            for (int tap = 0; tap < 4; tap++) {
                add(sum, at(u + near[tap][0] * stepX, v + near[tap][1] * stepY), UP_NEAR);
                add(sum, at(u + far[tap][0] * stepX, v + far[tap][1] * stepY), UP_FAR);
            }
            return sum;
        }
    }

    /** @param pixels the finished frame as Java draws it, `0xRRGGBB`, row by row from the top */
    public BloomPyramid(int[] pixels, int width, int height) {
        this(stored(pixels, width, height));
    }

    /**
     * @param shown the frame as the grade reads it, three channels a pixel from nothing up, a value past
     *     one standing for light past the top, row by row from the top
     */
    public BloomPyramid(float[] shown, int width, int height) {
        this(new Level(width, height, shown));
    }

    private static Level stored(int[] pixels, int width, int height) {
        Level stored = Level.sized(width, height);
        for (int index = 0; index < pixels.length; index++) {
            for (int channel = 0; channel < 3; channel++) {
                stored.light[index * 3 + channel] = (pixels[index] >> (16 - channel * 8) & 0xFF) / 255f;
            }
        }
        return stored;
    }

    private BloomPyramid(Level frame) {
        this.frame = frame;
        Level above = frame;
        for (int level = 0; level < down.length; level++) {
            down[level] = halved(above);
            above = down[level];
        }
        Level lower = down[down.length - 1];
        for (int level = down.length - 2; level >= 0; level--) {
            Level own = down[level];
            Level added = Level.sized(own.width, own.height);
            for (int y = 0; y < own.height; y++) {
                for (int x = 0; x < own.width; x++) {
                    float[] light = lower.upFiltered((x + 0.5f) / own.width, (y + 0.5f) / own.height);
                    int index = own.texel(x, y);
                    for (int channel = 0; channel < 3; channel++) {
                        added.light[index + channel] = own.light[index + channel] + light[channel];
                    }
                }
            }
            lower = added;
        }
        up = lower;
    }

    /**
     * The scene light at `u`, `v`, the frame's channels between its four nearest pixels as a linear
     * sampler reads the stored frame, then decoded and taken back to scene light.
     */
    public float[] scene(float u, float v) {
        float atX = u * frame.width - 0.5f;
        float atY = v * frame.height - 0.5f;
        int left = (int) Math.floor(atX);
        int top = (int) Math.floor(atY);
        float across = atX - left;
        float down = atY - top;
        float[] shown = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            float stored = (stored(left, top, channel) * (1 - across) + stored(left + 1, top, channel) * across)
                * (1 - down) + (stored(left, top + 1, channel) * (1 - across)
                + stored(left + 1, top + 1, channel) * across) * down;
            shown[channel] = Srgb.decode(stored);
        }
        return AutoExposure.scene(shown);
    }

    public int width() {
        return frame.width;
    }

    public int height() {
        return frame.height;
    }

    /** A level as the way down drew it, counted from one at half the frame. */
    public Level level(int level) {
        return down[level - 1];
    }

    /** The scene light the grade adds {@link EngineValues#BLOOM_INTENSITY} of at `u`, `v`. */
    public float[] bloom(float u, float v) {
        return up.upFiltered(u, v);
    }

    private float stored(int x, int y, int channel) {
        return frame.light[frame.texel(x, y) + channel];
    }

    private Level halved(Level above) {
        Level level = Level.sized(Math.max(1, above.width >> 1), Math.max(1, above.height >> 1));
        float stepX = DOWN_REACH / above.width;
        float stepY = DOWN_REACH / above.height;
        for (int y = 0; y < level.height; y++) {
            for (int x = 0; x < level.width; x++) {
                float u = (x + 0.5f) / level.width;
                float v = (y + 0.5f) / level.height;
                float[] sum = new float[3];
                add(sum, read(above, u, v), CENTRE);
                for (int tap = 0; tap < 4; tap++) {
                    add(sum, read(above, u + (tap % 2 == 0 ? -stepX : stepX), v + (tap < 2 ? -stepY : stepY)),
                        DIAGONAL);
                }
                System.arraycopy(sum, 0, level.light, level.texel(x, y), 3);
            }
        }
        return level;
    }

    /** The level above at a place: the frame as a linear sampler reads it, any other level as stored. */
    private float[] read(Level above, float u, float v) {
        return above == frame ? scene(Math.clamp(u, 0, 1), Math.clamp(v, 0, 1)) : above.at(u, v);
    }

    private static void add(float[] sum, float[] light, float weight) {
        for (int channel = 0; channel < 3; channel++) {
            sum[channel] += weight * light[channel];
        }
    }
}
