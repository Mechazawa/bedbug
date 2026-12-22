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
    private static final float SECONDS_PER_FRAME = 1 / 20f / FRAMES_PER_TICK;

    /**
     * Going under at sky level 15 in the beach's fog, Bedrock showed blue 0.170353 on the first tick,
     * 0.020442 more on each tick after, and 0.851765 from the 34th tick on.
     */
    @Test
    void goingUnderTheColourRampsUpATickAtATime() {
        UnderwaterAmbient eased = afterALongTimeInTheAir();
        water(eased, BEACH, 15);
        assertEquals(0.170353f, eased.shown().z, DELTA);
        water(eased, BEACH, 15);
        assertEquals(0.190795f, eased.shown().z, DELTA);
        for (int tick = 2; tick < 34; tick++) water(eased, BEACH, 15);
        assertEquals(0.851765f * 0.992f, eased.shown().z, DELTA);
        assertTrue(!eased.settled());
        water(eased, BEACH, 15);
        assertEquals(0.851765f, eased.shown().z, DELTA);
        assertTrue(eased.settled());
    }

    /**
     * The water vision timer is not reset on entry: 100 ticks in water and 4 out leave it at 3, which
     * is still whole, and 11 out leave nothing of 5.
     */
    @Test
    void aShortTimeOutOfTheWaterLeavesTheRampWhereItWas() {
        UnderwaterAmbient eased = afterALongTimeInTheAir();
        for (int tick = 0; tick < 100; tick++) water(eased, BEACH, 15);
        for (int tick = 0; tick < 4; tick++) air(eased, BEACH, 15);
        assertNull(eased.shown());
        assertTrue(eased.settled());
        water(eased, BEACH, 15);
        assertEquals(0.851765f, eased.shown().z, DELTA);
        for (int tick = 0; tick < 19; tick++) air(eased, BEACH, 15);
        water(eased, BEACH, 15);
        // 3.05 after the last dip, less 9.5 out of the water.
        assertEquals(0.170353f, eased.shown().z, DELTA);
    }

    /** 30 ticks in water and one out leave the timer at 1, which shows 0.2 + 0.48 of the colour. */
    @Test
    void theTimerFallsTenTimesAsFastAsItRises() {
        UnderwaterAmbient eased = afterALongTimeInTheAir();
        for (int tick = 0; tick < 30; tick++) water(eased, BEACH, 15);
        air(eased, BEACH, 15);
        water(eased, BEACH, 15);
        assertEquals(0.851765f * (0.2f + 0.48f), eased.shown().z, DELTA);
    }

    /**
     * The brightness moves a tenth of the way to the eye's light each tick in water, and to 1 in the
     * air, whatever the light there.
     */
    @Test
    void theBrightnessMovesATenthATickAndTowardOneInTheAir() {
        float dim = SurfaceLight.Ambient.underWaterBrightness(5, 0, 0);
        UnderwaterAmbient eased = afterALongTimeInTheAir();
        for (int tick = 0; tick < 400; tick++) water(eased, BEACH, 5);
        for (int tick = 0; tick < 5; tick++) air(eased, BEACH, 5);
        water(eased, BEACH, 5);
        float expected = dim;
        for (int tick = 0; tick < 5; tick++) expected += (1 - expected) * 0.1f;
        expected += (dim - expected) * 0.1f;
        assertEquals(expected, brightness(eased, 1, SurfaceLight.Ambient.underWaterPush(15, 0)), 1e-4f);
    }

    /** A camera starts with no brightness, so a world opened under water climbs from dark. */
    @Test
    void theBrightnessStartsFromNothing() {
        UnderwaterAmbient eased = new UnderwaterAmbient();
        water(eased, BEACH, 15);
        assertEquals(0.1f, brightness(eased, 0.2f, SurfaceLight.Ambient.underWaterPush(15, 0)), DELTA);
    }

    /** In the End the brightness is 1 at once. */
    @Test
    void inTheEndTheBrightnessIsWholeAtOnce() {
        UnderwaterAmbient eased = new UnderwaterAmbient();
        eased.tick(BEACH, new UnderwaterAmbient.Eye(0, 0, 0, true, true, true));
        assertEquals(1, brightness(eased, 0.2f, SurfaceLight.Ambient.underWaterPush(0, 0)), DELTA);
    }

    /** In lava and powder snow the brightness goes to the eye's light, as in water. */
    @Test
    void inLavaTheBrightnessFollowsTheEyesLight() {
        UnderwaterAmbient eased = afterALongTimeInTheAir();
        UnderwaterAmbient.Eye lava = new UnderwaterAmbient.Eye(5, 0, 0, false, true, false);
        for (int tick = 0; tick < 400; tick++) eased.tick(BEACH, lava);
        water(eased, BEACH, 5);
        assertEquals(SurfaceLight.Ambient.underWaterBrightness(5, 0, 0),
            brightness(eased, 0.2f, SurfaceLight.Ambient.underWaterPush(15, 0)), 1e-4f);
    }

    /**
     * The fog colour is the water fog's own: it holds while the eye is in the air and is set at once
     * to its target on the first tick back in water, then keeps 0.3 of its gap a second of drawn
     * frames, whatever the ticks.
     */
    @Test
    void theFogColourHoldsInTheAirAndFollowsInDrawnSeconds() {
        Vector3f river = SurfaceLightTest.bytes(0x00, 0x84, 0xff);
        UnderwaterAmbient eased = afterALongTimeInTheAir();
        for (int tick = 0; tick < 40; tick++) tick(eased, BEACH, 15, true);
        for (int tick = 0; tick < 400; tick++) tick(eased, river, 15, false);
        water(eased, BEACH, 15);
        float push = SurfaceLight.Ambient.underWaterPush(15, 0);
        for (int tick = 0; tick < 40; tick++) water(eased, river, 15);
        // Ticks alone leave the colour where it was set.
        assertEquals(SurfaceLight.Ambient.underWater(BEACH, 1, push).y, eased.shown().y, 1e-4f);
        eased.frame(2);
        Vector3f twoSeconds = new Vector3f(BEACH).lerp(river, 1 - 0.3f * 0.3f);
        assertEquals(SurfaceLight.Ambient.underWater(twoSeconds, 1, push).y, eased.shown().y, 1e-4f);
    }

    /** The push holds its value from the water while the eye is in the air. */
    @Test
    void inTheAirThePushHolds() {
        UnderwaterAmbient eased = afterALongTimeInTheAir();
        for (int tick = 0; tick < 400; tick++) tick(eased, BEACH, 5, true);
        for (int tick = 0; tick < 400; tick++) tick(eased, BEACH, 15, false);
        water(eased, BEACH, 15);
        float push = (eased.shown().z / 0.2f - BEACH.z) / (1 - BEACH.z);
        assertEquals(SurfaceLight.Ambient.underWaterPush(5, 0), push, 1e-4f);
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
     * of no time drawn over them, which move the push alone.
     */
    private static float shownAfterAStep(int frames) {
        UnderwaterAmbient eased = afterALongTimeInTheAir();
        for (int tick = 0; tick < 400; tick++) tick(eased, BEACH, 15, true);
        for (int tick = 0; tick < 4; tick++) water(eased, BEACH, 5);
        for (int frame = 0; frame < frames; frame++) eased.frame(0);
        return eased.shown().z;
    }

    private static void tick(UnderwaterAmbient eased, Vector3f fog, int skyLevel, boolean underWater) {
        if (underWater) {
            water(eased, fog, skyLevel);
        } else {
            air(eased, fog, skyLevel);
        }
        for (int frame = 0; frame < FRAMES_PER_TICK; frame++) eased.frame(SECONDS_PER_FRAME);
    }

    private static void water(UnderwaterAmbient eased, Vector3f fog, int skyLevel) {
        eased.tick(fog, new UnderwaterAmbient.Eye(skyLevel, 0, 0, true, true, false));
    }

    private static void air(UnderwaterAmbient eased, Vector3f fog, int skyLevel) {
        eased.tick(fog, new UnderwaterAmbient.Eye(skyLevel, 0, 0, false, false, false));
    }

    /** A camera whose brightness has climbed to 1. */
    private static UnderwaterAmbient afterALongTimeInTheAir() {
        UnderwaterAmbient eased = new UnderwaterAmbient();
        for (int tick = 0; tick < 400; tick++) air(eased, BEACH, 15);
        return eased;
    }

    /**
     * The brightness `b` behind a shown colour, read off the beach fog's blue, its brightest channel:
     * `ramp (C b (1 - w) + w)`.
     */
    private static float brightness(UnderwaterAmbient eased, float ramp, float push) {
        return (eased.shown().z / ramp - push) / (BEACH.z * (1 - push));
    }
}
