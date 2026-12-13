package at.ioexception.mcaddon.bedrock.grading;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Bedrock's bloom pyramid against numbers worked out by hand. */
class BloomPyramidTest {
    private static final int WIDTH = 1060;
    private static final int HEIGHT = 689;

    /**
     * The way down keeps a flat field and every step up keeps 0.996 of it, so level one leaves the way
     * up at `1 + 0.996 + ... + 0.996^5` of the field and the grade's read of it is
     * `0.996 + ... + 0.996^6`, 5.9165 of the field.
     */
    @Test
    void aFlatFieldBloomsByItsSixLevels() {
        int[] pixels = new int[WIDTH * HEIGHT];
        Arrays.fill(pixels, 0x777777);
        BloomPyramid pyramid = new BloomPyramid(pixels, WIDTH, HEIGHT);
        float scene = AutoExposure.luminance(pyramid.scene(0.5f, 0.5f));
        float gained = 0;
        for (int step = 1; step <= EngineValues.BLOOM_LEVELS; step++) {
            gained += (float) Math.pow(0.996, step);
        }
        assertEquals(gained * scene, AutoExposure.luminance(pyramid.bloom(0.3f, 0.7f)), 1e-3f * scene);
    }

    /**
     * The levels halve the frame down to 16 by 10 at 1060 by 689, and a lone bright pixel lends its light
     * to pixels hundreds of pixels away through the small levels, falling off with the distance.
     */
    @Test
    void aBrightPixelLendsItsLightFarAway() {
        int[] pixels = new int[WIDTH * HEIGHT];
        int middle = HEIGHT / 2 * WIDTH + WIDTH / 2;
        pixels[middle] = 0xFFFFFF;
        BloomPyramid pyramid = new BloomPyramid(pixels, WIDTH, HEIGHT);
        assertEquals(530, pyramid.level(1).width());
        assertEquals(16, pyramid.level(EngineValues.BLOOM_LEVELS).width());
        assertEquals(10, pyramid.level(EngineValues.BLOOM_LEVELS).height());

        float near = AutoExposure.luminance(pyramid.bloom(0.5f + 20f / WIDTH, 0.5f));
        float far = AutoExposure.luminance(pyramid.bloom(0.5f + 200f / WIDTH, 0.5f));
        assertTrue(far > 0, "the light reaches 200 pixels away");
        assertTrue(near > 4 * far, "the light near the pixel " + near + " is not well over that far off " + far);
    }
}
