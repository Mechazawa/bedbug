package at.ioexception.mcaddon.bedrock.pbr;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnderwaterAmbientTest {
    private static final Vector3f BEACH = SurfaceLightTest.bytes(0x15, 0x7c, 0xab);
    private static final float DELTA = 1e-5f;
    /** Bedrock's frames to a game tick at the 160 frames a second it was read at. */
    private static final int FRAMES_PER_TICK = 8;

    /**
     * Going under at sky level 15 in the beach's fog, Bedrock showed blue 0.170353 on the first tick,
     * 0.020442 more on each tick after, and 0.851765 from the 34th tick on.
     */
    @Test
    void goingUnderTheColourRampsUpATickAtATime() {
        UnderwaterAmbient eased = new UnderwaterAmbient();
        eased.tick(BEACH, 15, 0, 0, true);
        assertEquals(0.170353f, eased.shown().z, DELTA);
        eased.tick(BEACH, 15, 0, 0, true);
        assertEquals(0.190795f, eased.shown().z, DELTA);
        for (int tick = 2; tick < 34; tick++) eased.tick(BEACH, 15, 0, 0, true);
        assertEquals(0.851765f * 0.992f, eased.shown().z, DELTA);
        assertTrue(!eased.settled());
        eased.tick(BEACH, 15, 0, 0, true);
        assertEquals(0.851765f, eased.shown().z, DELTA);
        assertTrue(eased.settled());
    }

    /** Out of the water nothing is shown, and going under again starts the ramp afresh. */
    @Test
    void comingOutTheAirsColourStandsAtOnce() {
        UnderwaterAmbient eased = new UnderwaterAmbient();
        for (int tick = 0; tick < 40; tick++) eased.tick(BEACH, 15, 0, 0, true);
        eased.tick(BEACH, 15, 0, 0, false);
        assertNull(eased.shown());
        assertTrue(eased.settled());
        eased.tick(BEACH, 15, 0, 0, true);
        assertEquals(0.170353f, eased.shown().z, DELTA);
    }

    /**
     * The fog colour is the water fog's own: it holds while the eye is in the air and is set at once
     * to its target on the first tick back in water, then keeps 0.3 of its gap a second.
     */
    @Test
    void theFogColourHoldsInTheAirAndIsSetAtOnceGoingUnder() {
        Vector3f river = SurfaceLightTest.bytes(0x00, 0x84, 0xff);
        UnderwaterAmbient eased = new UnderwaterAmbient();
        for (int tick = 0; tick < 40; tick++) tick(eased, BEACH, 15, true);
        for (int tick = 0; tick < 400; tick++) tick(eased, river, 15, false);
        eased.tick(BEACH, 15, 0, 0, true);
        float push = SurfaceLight.Ambient.underWaterPush(15, 0);
        assertEquals(SurfaceLight.Ambient.underWater(BEACH, 1, push).mul(0.2f).y, eased.shown().y, DELTA);
        for (int tick = 0; tick < 40; tick++) eased.tick(river, 15, 0, 0, true);
        Vector3f twoSeconds = new Vector3f(BEACH).lerp(river, 1 - 0.3f * 0.3f);
        assertEquals(SurfaceLight.Ambient.underWater(twoSeconds, 1, push).y, eased.shown().y, 1e-4f);
    }

    /**
     * In the air the brightness keeps following the eye's light while the push holds its value from the
     * water: after level 5 water and 20 seconds of air at level 15, Bedrock entered level 15 water with
     * the push still at level 5's, which closed to within a few percent of level 15's in 0.3 seconds at
     * 160 frames a second.
     */
    @Test
    void inTheAirThePushHoldsWhileTheBrightnessFollows() {
        UnderwaterAmbient eased = new UnderwaterAmbient();
        for (int tick = 0; tick < 400; tick++) tick(eased, BEACH, 5, true);
        for (int tick = 0; tick < 400; tick++) tick(eased, BEACH, 15, false);
        eased.tick(BEACH, 15, 0, 0, true);
        Vector3f entered = eased.shown();
        Vector3f atEntry = SurfaceLight.Ambient.underWater(BEACH, 1,
            SurfaceLight.Ambient.underWaterPush(5, 0)).mul(0.2f);
        assertEquals(atEntry.z, entered.z, atEntry.z * 0.02f);
        for (int frame = 0; frame < FRAMES_PER_TICK; frame++) eased.frame();
        Vector3f held = SurfaceLight.Ambient.underWater(BEACH, 1,
            SurfaceLight.Ambient.underWaterPush(5, 0)).mul(0.2f);
        Vector3f fresh = SurfaceLight.Ambient.underWater(BEACH, 1, SurfaceLight.Ambient.underWaterPush(15, 0))
            .mul(0.2f);
        // One tick of frames has moved the push a little under half of the way.
        assertTrue(eased.shown().z > held.z && eased.shown().z < (held.z + fresh.z) / 2,
            () -> "entering level 15 water shows blue " + eased.shown().z + ", not between " + held.z
                + " and half of the way to " + fresh.z);
        for (int tick = 1; tick < 6; tick++) tick(eased, BEACH, 15, true);
        float ramp = 0.2f + 0.024f * 5;
        assertEquals(fresh.z / 0.2f, eased.shown().z / ramp, fresh.z / 0.2f * 0.02f);
    }

    /**
     * The push follows a step through two filters a drawn frame, the first moving 0.1 of its gap and the
     * second 0.167446 of its gap to the first after its move (read from the Bedrock client 1.26.65.1),
     * so after `n` frames the gap is `A 0.832554^n + B 0.9^n` of the step, `B = 0.9 c / (c - 0.1)` and
     * `A = 1 - B`. It
     * closes faster in seconds at a higher frame rate: 0.2 seconds into a step, 33 frames at 164 frames
     * a second and 6 at 30.
     */
    @Test
    void thePushFollowsDrawnFramesThroughTwoFilters() {
        float start = shownAfterAStep(0);
        float end = shownAfterAStep(2000);
        for (int frames : new int[] {1, 6, 33}) {
            float gap = (shownAfterAStep(frames) - end) / (start - end);
            assertEquals(twoFilterGap(frames), gap, 1e-3, () -> frames + " frames into the step");
        }
    }

    private static double twoFilterGap(int frames) {
        double second = 0.167446;
        double carried = 0.9 * second / (second - 0.1);
        return (1 - carried) * Math.pow(1 - second, frames) + carried * Math.pow(0.9, frames);
    }

    /**
     * The blue shown four game ticks into a step from level 15 water to level 5, with `frames` frames
     * drawn over them. The brightness moves by the ticks alone, so it is the same whatever the frames.
     */
    private static float shownAfterAStep(int frames) {
        Vector3f river = SurfaceLightTest.bytes(0x00, 0x84, 0xff);
        UnderwaterAmbient eased = new UnderwaterAmbient();
        for (int tick = 0; tick < 400; tick++) tick(eased, river, 15, true);
        for (int tick = 0; tick < 4; tick++) eased.tick(river, 5, 0, 0, true);
        for (int frame = 0; frame < frames; frame++) eased.frame();
        return eased.shown().z;
    }

    private static void tick(UnderwaterAmbient eased, Vector3f fog, int skyLevel, boolean underWater) {
        eased.tick(fog, skyLevel, 0, 0, underWater);
        for (int frame = 0; frame < FRAMES_PER_TICK; frame++) eased.frame();
    }

    /**
     * Under water the brightness follows a step in the eye's light through two filters at 2.1 and
     * 1.21 a second, whose gap Bedrock read closing at 1.18 to 1.19 a second late in the step.
     */
    @Test
    void theBrightnessEasesThroughTwoFilters() {
        UnderwaterAmbient eased = new UnderwaterAmbient();
        Vector3f river = SurfaceLightTest.bytes(0x00, 0x84, 0xff);
        for (int tick = 0; tick < 40; tick++) tick(eased, river, 15, true);
        float push = SurfaceLight.Ambient.underWaterPush(5, 0);
        float from = SurfaceLight.Ambient.underWaterBrightness(15, 0, 0);
        float to = SurfaceLight.Ambient.underWaterBrightness(5, 0, 0);
        float[] gaps = new float[7];
        for (int second = 0; second < gaps.length; second++) {
            for (int tick = 0; tick < 20; tick++) tick(eased, river, 5, true);
            // The river's colour has no red, and its blue is its brightest channel: b (1 - w) + w.
            float brightness = (eased.shown().z - push) / (1 - push);
            gaps[second] = (brightness - to) / (from - to);
        }
        // Both filters start at the old brightness, so after t seconds the gap is
        // ((2a - c) e^-ct - a e^-at) / (a - c) of the step.
        double expectedFirst = ((2 * 2.1 - 1.21) * Math.exp(-1.21) - 2.1 * Math.exp(-2.1)) / (2.1 - 1.21);
        assertEquals(expectedFirst, gaps[0], 1e-4);
        double lateRate = Math.log(gaps[5] / gaps[6]);
        assertTrue(lateRate > 1.18 && lateRate < 1.25, () -> "the late rate is " + lateRate + " a second");
    }
}
