package at.ioexception.mcaddon.bedrock.water;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How far and which way Bedrock's under-water motes drift. */
class MoteDriftTest {
    private static final int TICKS_A_SECOND = 20;

    /** Bedrock's ten layers drift at 0.097 blocks a second on average (FINDINGS-RE section 75.3). */
    @Test
    void theMotesDriftAtBedrocksMeanSpeed() {
        double total = 0;
        int steps = 0;
        for (long seed = 1; seed <= 20; seed++) {
            MoteDrift drift = new MoteDrift(seed);
            double[][] last = places(drift);
            for (long tick = 0; tick < 20 * 60 * TICKS_A_SECOND; tick++) {
                drift.tick(tick);
                double[][] now = places(drift);
                for (int layer = 0; layer < MoteDrift.LAYERS; layer++) {
                    total += moved(last[layer], now[layer]);
                    steps++;
                }
                last = now;
            }
        }
        double perSecond = total / steps * TICKS_A_SECOND;
        assertEquals(0.097, perSecond, 0.01, () -> "the motes drifted " + perSecond + " blocks a second on average.");
    }

    /**
     * Over ten seconds the layers' mean drift stays near Bedrock's, whose ten second means ran from 0.065
     * to 0.126 blocks a second over 160 seconds (FINDINGS-RE section 75.3).
     */
    @Test
    void tenSecondsOfDriftStayNearBedrocksMean() {
        int window = 10 * TICKS_A_SECOND;
        double slowest = Double.MAX_VALUE;
        double fastest = 0;
        for (long seed = 1; seed <= 5; seed++) {
            MoteDrift drift = new MoteDrift(seed);
            double[][] last = places(drift);
            double total = 0;
            for (long tick = 1; tick <= 60L * window; tick++) {
                drift.tick(tick);
                double[][] now = places(drift);
                for (int layer = 0; layer < MoteDrift.LAYERS; layer++) total += moved(last[layer], now[layer]);
                last = now;
                if (tick % window != 0) continue;
                double perSecond = total / MoteDrift.LAYERS / 10;
                slowest = Math.min(slowest, perSecond);
                fastest = Math.max(fastest, perSecond);
                total = 0;
            }
        }
        double low = slowest;
        double high = fastest;
        assertTrue(low >= 0.05 && high <= 0.15, () -> "ten second means ran from " + low + " to " + high
            + " blocks a second.");
    }

    /**
     * The wind keeps close to level and turns over tens of seconds, as Bedrock's measured headings do: a
     * heading 50 seconds on is mostly another one.
     */
    @Test
    void theMotesDriftCloseToLevelAndTurnWithTheWind() {
        MoteDrift drift = new MoteDrift(7);
        long apart = 50 * TICKS_A_SECOND;
        int readings = 40;
        double slopes = 0;
        double cosines = 0;
        float[] before = null;
        for (long tick = 0; tick < apart * readings; tick++) {
            drift.tick(tick);
            float[] slots = drift.slots(1);
            slopes += Math.abs(slots[4]);
            if (tick % apart != 0) continue;
            if (before != null) cosines += before[3] * slots[3] + before[4] * slots[4] + before[5] * slots[5];
            before = slots;
        }
        double slope = slopes / (apart * readings);
        double cosine = cosines / (readings - 1);
        assertTrue(slope < 0.15, () -> "a layer drifted at a mean slope of " + slope + ".");
        assertTrue(cosine < 0.6, () -> "headings 50 seconds apart met at a mean cosine of " + cosine + ".");
    }

    /**
     * A drawn frame shows each layer at the partial tick's share of the way from its place before the
     * last tick to its place after it, across the wrap of the period too (FINDINGS-RE section 63.5).
     */
    @Test
    void aFrameShowsEachLayerPartWayThroughItsLastTick() {
        MoteDrift drift = new MoteDrift(3);
        for (long tick = 0; tick < 40 * TICKS_A_SECOND; tick++) {
            double[][] before = places(drift);
            drift.tick(tick);
            double[][] after = places(drift);
            float[] start = drift.slots(0);
            float[] middle = drift.slots(0.5f);
            float[] end = drift.slots(1);
            for (int layer = 0; layer < MoteDrift.LAYERS; layer++) {
                for (int axis = 0; axis < 3; axis++) {
                    int slot = layer * MoteDrift.SLOTS_PER_LAYER + axis;
                    double half = before[layer][axis] + 0.5 * signedStep(before[layer][axis], after[layer][axis]);
                    assertEquals(0, signedStep(before[layer][axis], start[slot]), 1e-4);
                    assertEquals(0, signedStep(half, middle[slot]), 1e-4);
                    assertEquals(0, signedStep(after[layer][axis], end[slot]), 1e-4);
                }
            }
        }
    }

    private static double signedStep(double from, double to) {
        double step = to - from;
        return step - MoteDrift.PERIOD * Math.rint(step / MoteDrift.PERIOD);
    }

    private static double[][] places(MoteDrift drift) {
        double[][] places = new double[MoteDrift.LAYERS][];
        for (int layer = 0; layer < MoteDrift.LAYERS; layer++) places[layer] = drift.place(layer);
        return places;
    }

    private static double moved(double[] from, double[] to) {
        double squared = 0;
        for (int axis = 0; axis < 3; axis++) {
            double step = signedStep(from[axis], to[axis]);
            squared += step * step;
        }
        return Math.sqrt(squared);
    }
}
