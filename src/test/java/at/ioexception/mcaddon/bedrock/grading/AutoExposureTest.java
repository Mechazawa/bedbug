package at.ioexception.mcaddon.bedrock.grading;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Bedrock's auto exposure and `generic` curve against numbers worked out by hand. */
class AutoExposureTest {
    /** `generic` shows the middle grey at `0.18 / (0.997265 * 0.18 + 1.1152)`. */
    @Test
    void genericShowsTheMiddleGreyAtItsCurve() {
        assertEquals(0.139028f, ToneMapper.GENERIC.map(new float[] {0.18f, 0.18f, 0.18f}, 1)[1], 1e-6f);
    }

    /** Inverting `generic` gives back the light it mapped, a saturated colour included. */
    @Test
    void genericIsUndoneByItsInverse() {
        for (float[] light : new float[][] {{0.05f, 0.1f, 0.3f}, {2f, 0.5f, 0.1f}, {8f, 7f, 6f}}) {
            assertArrayEquals(light, ToneMapper.unmapGeneric(ToneMapper.GENERIC.map(light, 1)), 1e-3f * light[0],
                Arrays.toString(light));
        }
    }

    /**
     * The average is that of the brightest fifth of the frame: 80 pixels at 0.01 and 20 at 4 average
     * to the bin 4 falls in, `int((2 + 3) / 20 * 254 + 1)`, 64, which stands for `2^(63 * 20 / 254 - 3)`,
     * 3.89232.
     */
    @Test
    void theAverageIsOfTheBrightestFifth() {
        float[] frame = new float[100];
        Arrays.fill(frame, 0, 80, 0.01f);
        Arrays.fill(frame, 80, 100, 4f);

        assertEquals(3.89232f, AutoExposure.average(frame), 1e-4f);
    }

    /** A second at a rate of one moves the average `1 - 1/e` of the way, in stops: from 1 toward 4, 2.40199. */
    @Test
    void theAverageAdaptsInStops() {
        assertEquals(2.40199f, AutoExposure.adapt(1, 4, 1), 1e-4f);
    }

    /** The average is held to `2^-3` and `2^4` before it exposes the frame. */
    @Test
    void theExposureStopsAtTheClamps() {
        assertEquals(0.18f / 16, AutoExposure.exposure(100), 1e-7f);
        assertEquals(0.18f * 8, AutoExposure.exposure(0.001f), 1e-6f);
        assertEquals(0.09f, AutoExposure.exposure(2), 1e-7f);
    }
}
