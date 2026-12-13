package at.ioexception.mcaddon.bedrock.pbr;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnderwaterAmbientTest {
    private static final Vector3f BEACH = SurfaceLightTest.bytes(0x15, 0x7c, 0xab);
    private static final float DELTA = 1e-5f;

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
     * In the air the brightness keeps following the eye's light while the push holds its value from the
     * water: after level 5 water and 20 seconds of air at level 15, Bedrock entered level 15 water with
     * the push still at level 5's, which closed to within 1 % of level 15's in 0.3 seconds.
     */
    @Test
    void inTheAirThePushHoldsWhileTheBrightnessFollows() {
        UnderwaterAmbient eased = new UnderwaterAmbient();
        for (int tick = 0; tick < 400; tick++) eased.tick(BEACH, 5, 0, 0, true);
        for (int tick = 0; tick < 400; tick++) eased.tick(BEACH, 15, 0, 0, false);
        eased.tick(BEACH, 15, 0, 0, true);
        Vector3f held = SurfaceLight.Ambient.underWater(BEACH, 1,
            SurfaceLight.Ambient.underWaterPush(5, 0)).mul(0.2f);
        Vector3f fresh = SurfaceLight.Ambient.underWater(BEACH, 1, SurfaceLight.Ambient.underWaterPush(15, 0))
            .mul(0.2f);
        // One tick of the push's filter has already run, a little under half of the way.
        assertTrue(eased.shown().z > held.z && eased.shown().z < (held.z + fresh.z) / 2,
            () -> "entering level 15 water shows blue " + eased.shown().z + ", not between " + held.z
                + " and half of the way to " + fresh.z);
        for (int tick = 1; tick < 6; tick++) eased.tick(BEACH, 15, 0, 0, true);
        float ramp = 0.2f + 0.024f * 5;
        assertEquals(fresh.z / 0.2f, eased.shown().z / ramp, fresh.z / 0.2f * 0.01f);
    }

    /**
     * Under water the brightness follows a step in the eye's light through two filters at 2.1 and
     * 1.21 a second, whose gap Bedrock read closing at 1.18 to 1.19 a second late in the step.
     */
    @Test
    void theBrightnessEasesThroughTwoFilters() {
        UnderwaterAmbient eased = new UnderwaterAmbient();
        Vector3f river = SurfaceLightTest.bytes(0x00, 0x84, 0xff);
        for (int tick = 0; tick < 40; tick++) eased.tick(river, 15, 0, 0, true);
        float push = SurfaceLight.Ambient.underWaterPush(5, 0);
        float from = SurfaceLight.Ambient.underWaterBrightness(15, 0, 0);
        float to = SurfaceLight.Ambient.underWaterBrightness(5, 0, 0);
        float[] gaps = new float[7];
        for (int second = 0; second < gaps.length; second++) {
            for (int tick = 0; tick < 20; tick++) eased.tick(river, 5, 0, 0, true);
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
