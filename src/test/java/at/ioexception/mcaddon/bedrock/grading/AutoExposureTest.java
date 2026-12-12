package at.ioexception.mcaddon.bedrock.grading;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Bedrock's auto exposure and `generic` curve against numbers worked out by hand. */
class AutoExposureTest {
    /**
     * The engine works `b` and `c` out of a mid in of 0.3 shown at 0.18 and a top of 500 shown at one:
     * `b = (0.3 - 500 * 0.18) / (0.3 * 0.18 - 500 * 0.18)`, 0.997265, and `c = 500 - 500 b`, 1.3675232
     * in the single precision the engine works in. The middle grey shows at `0.18 / (0.18 b + c)`,
     * 0.116352.
     */
    @Test
    void genericShowsTheMiddleGreyAtItsCurve() {
        assertEquals(0.997265f, EngineValues.GENERIC_SCALE, 1e-6f);
        assertEquals(1.3675232f, EngineValues.GENERIC_OFFSET, 1e-6f);
        assertEquals(0.116352f, ToneMapper.GENERIC.map(new float[] {0.18f, 0.18f, 0.18f}, 1)[1], 1e-5f);
    }

    /**
     * Inverting `generic` gives back the light it mapped up to the brightest a pixel of Java's frame is
     * read as, a saturated colour included.
     */
    @Test
    void genericIsUndoneByItsInverse() {
        for (float[] light : new float[][] {{0.05f, 0.1f, 0.3f}, {2f, 0.5f, 0.1f}, {4f, 3.5f, 3f}}) {
            assertArrayEquals(light, ToneMapper.unmapGeneric(ToneMapper.GENERIC.map(light, 1)), 1e-3f * light[0],
                Arrays.toString(light));
        }
    }

    /**
     * The average is that of the brightest fifth of the histogram's weight: in a frame of 10 by 10 whose
     * two middle rows are at 4 and the rest at 0.01, those 20 pixels hold over half the weight, so the
     * fifth is all theirs and averages to the bin 4 falls in, `int((2 + 3) / 20 * 254 + 1)`, 64, which
     * stands for `2^(63 * 20 / 254 - 3)`, 3.89232.
     */
    @Test
    void theAverageIsOfTheBrightestFifth() {
        float[] frame = new float[100];
        Arrays.fill(frame, 0.01f);
        Arrays.fill(frame, 40, 60, 4f);

        assertEquals(3.89232f, AutoExposure.average(frame, 10), 1e-4f);
    }

    /**
     * A pixel counts `floor(256 exp(-25 d^2)) / 256` of a pixel at the middle, `d` its distance from the
     * middle with each axis running 0 to 1, so one over 0.471 away counts nothing. In a frame of 10 by
     * 10 at 0.01, four pixels at 4 in a corner count nothing and leave the average at the histogram's
     * floor, 2^-3, where the same four at the middle hold more than a fifth of the weight and take it.
     */
    @Test
    void aPixelCountsLessTheFurtherItLiesFromTheMiddle() {
        assertEquals(0.125f, AutoExposure.average(litAt(0, 0), 10), 1e-4f);
        assertEquals(3.89232f, AutoExposure.average(litAt(4, 4), 10), 1e-4f);
    }

    /** A frame of 10 by 10 at 0.01 with a block of 2 by 2 at 4 from this row and column. */
    private static float[] litAt(int row, int column) {
        float[] frame = new float[100];
        Arrays.fill(frame, 0.01f);
        for (int down = 0; down < 2; down++) {
            Arrays.fill(frame, (row + down) * 10 + column, (row + down) * 10 + column + 2, 4f);
        }
        return frame;
    }

    /** A second at a rate of one moves the average `1 - 1/e` of the way, in stops: from 1 toward 4, 2.40199. */
    @Test
    void theAverageAdaptsInStops() {
        assertEquals(2.40199f, AutoExposure.adapt(1, 4, 1), 1e-4f);
    }

    /** The average is held to `0.125 * 2^-3` and `0.125 * 2^4`, 0.015625 and 2, before it exposes the frame. */
    @Test
    void theExposureStopsAtTheClamps() {
        assertEquals(0.09f, AutoExposure.exposure(100), 1e-7f);
        assertEquals(11.52f, AutoExposure.exposure(0.001f), 1e-5f);
        assertEquals(0.18f, AutoExposure.exposure(1), 1e-7f);
    }

    /**
     * A frame value above one, which only Bedbug Vibrant writes, is that many times the light white is
     * read as at the top over PAST_TOP, colour kept, and generic's colour is not given back to it: the
     * sun's disc reads as scene light the bloom and the tone mapper see whole. One, Java's own white, is
     * read as the top.
     */
    @Test
    void aValueAboveOneIsThatManyTimesTheTop() {
        float top = (float) ToneMapper.topExposed();
        float perOne = top / ToneMapper.PAST_TOP;
        assertArrayEquals(new float[] {top, top, top}, ToneMapper.unmapGeneric(new float[] {1, 1, 1}), 1e-4f * top);
        assertArrayEquals(new float[] {100 * perOne, 80 * perOne, 60 * perOne},
            ToneMapper.unmapGeneric(new float[] {100, 80, 60}), 1e-3f * top);
        assertArrayEquals(new float[] {1, 1, 1}, ToneMapper.beyondGeneric(new float[] {100, 80, 60}), 0);
    }

    /**
     * The top, handed on past it as PAST_TOP, reads back as the same light as the top handed on as
     * `generic` shows it, and neither is given any colour back, so the light crossing the top has no
     * step.
     */
    @Test
    void theTopHandedOnEitherWayReadsAsTheSameLight() {
        float top = (float) ToneMapper.topExposed();
        float[] shown = ToneMapper.GENERIC.map(new float[] {top, top, top}, 0);
        float[] past = {ToneMapper.PAST_TOP, ToneMapper.PAST_TOP, ToneMapper.PAST_TOP};
        assertArrayEquals(ToneMapper.unmapGeneric(shown), ToneMapper.unmapGeneric(past), 1e-3f * top);
        assertArrayEquals(ToneMapper.beyondGeneric(shown), ToneMapper.beyondGeneric(past), 1e-3f);
    }
}
