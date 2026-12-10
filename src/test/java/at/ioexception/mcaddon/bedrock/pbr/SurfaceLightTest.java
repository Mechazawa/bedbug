package at.ioexception.mcaddon.bedrock.pbr;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The light a texel reflects, against numbers worked out by hand.
 *
 * Most cases look straight at a surface under a full sky of one and no block light, with a black sky
 * so the ambient specular reflects only the floor. There the GGX distribution of a fully rough surface
 * is `1 / pi`, Smith's shadowing is `(1 / 1.0001)^2`, so the specular term is
 * `F * 0.99980003 / 4.0001 = F * 0.24994376`. The diffuse ambient light is Bedrock's sky ambient
 * colour (0.473333, 0.655911, 1) times 0.25 x (100 + 0.02) lux, times 0.8 pi / 100 = 0.025132741 per
 * lux: (0.2974627, 0.4122035, 0.6284442).
 */
class SurfaceLightTest {
    private static final float DELTA = 1e-5f;
    private static final Vector3f OUT = new Vector3f(0, 0, 1);
    private static final SurfaceLight.Light OPEN = SurfaceLight.Light.open(new Vector3f(1), new Vector3f());

    /** Grey at half, lit head on: 0.8 x (0.96 x 0.5 + 0.04 x 0.24994376), plus half the ambient light. */
    @Test
    void litHeadOnARoughDielectricTakesTheSunAndTheAmbientLight() {
        assertColour(0.5407299f, 0.5980999f, 0.7062203f,
            SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, OUT, 0, 0, 1, OPEN, 0));
    }

    /** Lit edge on, the sun adds nothing, and half the ambient light is left. */
    @Test
    void litEdgeOnASurfaceTakesOnlyTheAmbientLight() {
        assertColour(0.1487317f, 0.2061017f, 0.3142221f,
            SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, new Vector3f(1, 0, 0), 0, 0, 1, OPEN, 0));
    }

    /** Seen from behind, the ambient specular reads the split sum at a facing of nought, a number. */
    @Test
    void seenFromBehindASurfaceStillTakesItsLight() {
        Vector3f lit = SurfaceLight.shade(new Vector3f(0.5f), OUT, new Vector3f(0.6f, 0, -0.8f), OUT, 0, 0, 1, OPEN, 0);
        assertTrue(lit.isFinite() && lit.x > 0, () -> "seen from behind the surface is lit " + lit);
    }

    /** A glowing texel adds its whole albedo times the emissive channel. */
    @Test
    void anEmissiveTexelAddsItsAlbedo() {
        assertColour(0.5407299f + 0.5f, 0.5980999f + 0.5f, 0.7062203f + 0.5f,
            SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, OUT, 0, 1, 1, OPEN, 0));
    }

    /**
     * The glow mixes the albedo toward its Rec. 709 luminance by the desaturation before it is
     * weighed by the emissive channel. For (0.8, 0.2, 0) the luminance is 0.17008 + 0.14304 =
     * 0.31312, so at 0.5 the glow is (0.55656, 0.25656, 0.15656), and at an emissive of 0.5 half of that.
     */
    @Test
    void anEmissiveTexelsGlowIsDesaturatedTowardItsLuminance() {
        Vector3f glow = SurfaceLight.emission(new Vector3f(0.8f, 0.2f, 0), 0.5f, 0.5f);
        assertEquals(0.27828f, glow.x, DELTA);
        assertEquals(0.12828f, glow.y, DELTA);
        assertEquals(0.07828f, glow.z, DELTA);
        Vector3f unchanged = SurfaceLight.emission(new Vector3f(0.8f, 0.2f, 0), 0.5f, 0);
        assertEquals(0.4f, unchanged.x, DELTA);
        assertEquals(0, unchanged.z, DELTA);
    }

    @Test
    void theDesaturationReachesTheShadedLight() {
        Vector3f albedo = new Vector3f(0.8f, 0.2f, 0);
        Vector3f plain = SurfaceLight.shade(albedo, OUT, OUT, OUT, 0, 1, 1, OPEN, 0);
        Vector3f grey = SurfaceLight.shade(albedo, OUT, OUT, OUT, 0, 1, 1, OPEN, 0.5f);
        assertEquals(plain.x - 0.8f + 0.55656f, grey.x, DELTA);
        assertEquals(plain.z - 0f + 0.15656f, grey.z, DELTA);
    }

    /**
     * A metal has no diffuse term and reflects the sun in its own colour, 0.8 x 0.24994376 of it. With
     * a black sky its ambient specular is only the floor's 0.02 lux, 0.00050265, times the split sum of
     * about 0.337, under 2e-4 in all.
     */
    @Test
    void aMetalReflectsInItsOwnColour() {
        Vector3f lit = SurfaceLight.shade(new Vector3f(1, 0.5f, 0), OUT, OUT, OUT, 1, 0, 1, OPEN, 0);
        assertEquals(0.19995501f, lit.x, 2e-4f);
        assertEquals(0.09997750f, lit.y, 2e-4f);
        assertEquals(0, lit.z, 2e-4f);
    }

    /**
     * Bedrock's diffuse ambient adds 5.625 lux of each unit of block light to the sky's share, which at
     * a sky level of 0.8 falls to `mix(0.8^5, 0.8^3, c)` of 25.005 lux. Under the open sky (`c` of
     * 15/16) that is 0.50048, and with a block light of 0.1 a grey of half lit edge on takes
     * 0.5 x (sky colour x 25.005 x 0.50048 + 0.5625) x 0.025132741. With the camera deep underground
     * (`c` of nothing) the share is the fifth power alone, 0.32768.
     */
    @Test
    void theSkysAmbientShareFallsFromTheThirdToTheFifthPowerOfTheLevelAsTheCameraGoesUnderground() {
        assertColour(0.0815058f, 0.1102184f, 0.1643305f, edgeOn(new SurfaceLight.Ambient(1, new Vector3f(1),
            0.02f, 15 / 16f, SurfaceLight.Ambient.SKY)));
        assertColour(0.0558050f, 0.0746040f, 0.1100329f, edgeOn(new SurfaceLight.Ambient(1, new Vector3f(1),
            0.02f, 0, SurfaceLight.Ambient.SKY)));
    }

    /**
     * A lighting file's sky intensity scales the sky's share, and its ambient lux joins the sun's in it:
     * at 0.6, with a light map of half at full sky and an ambient of 0.037 lux, the share is
     * 0.25 x 0.6 x (50 + 0.037) = 7.505550 lux.
     */
    @Test
    void theSkyIntensityAndTheAmbientLuxSetTheSkysShare() {
        Vector3f found = new SurfaceLight.Ambient(0.6f, new Vector3f(1), 0.037f, 1, SurfaceLight.Ambient.SKY)
            .diffuse(new Vector3f(0.5f), 1, new Vector3f());
        assertColour(0.0892872f, 0.1237278f, 0.1886350f, found);
    }

    /**
     * Bedrock's volume takes `Sky.w s / (4 pi)` lux of the sky ambient per unit of solid angle, the
     * camera's level taken linearly: at noon in the open with Mojang's lighting, 25.005 x 0.9375 /
     * (4 pi) = 1.865520 lux, which is 0.046885 here. In the colour of `Sky.rgb` that is the 0.0277 in
     * red a sun's Lambert term takes in Bedrock, times 0.8.
     */
    @Test
    void theWatersVolumeTakesTheSkysLightAtTheCamerasLevelLinearly() {
        SurfaceLight.Ambient vanilla = SurfaceLight.Ambient.VANILLA;
        assertEquals(0.046885f, vanilla.volume(new Vector3f(1), 15 / 16f), 1e-5f);
        assertEquals(0.0277f * SurfaceLight.DIRECT, vanilla.volume(new Vector3f(1), 15 / 16f)
            * SurfaceLight.Ambient.SKY.x, 1e-4f);
        assertEquals(vanilla.volume(new Vector3f(1), 15 / 16f) / 2, vanilla.volume(new Vector3f(1), 15 / 32f), 1e-6f);
    }

    /**
     * Where neither the sky nor a block reaches, the floor is the ambient colour as its bytes over 255,
     * not decoded, times its lux: (128, 64, 32) at 0.037 lux.
     */
    @Test
    void theFloorIsTheAmbientColourAsWrittenTimesItsLux() {
        Vector3f found = new SurfaceLight.Ambient(1, new Vector3f(128, 64, 32).div(255), 0.037f, 1,
            SurfaceLight.Ambient.SKY)
            .diffuse(new Vector3f(1), 0, new Vector3f());
        assertColour(0.000466779f, 0.000233390f, 0.000116695f, found);
    }

    /**
     * A metal throws back the floor mixed toward its block light's specular share, 0.5625 lux at a
     * block light of one, by that share's luminance: 0.02 + (0.5625 - 0.02) x 0.5625 = 0.32515625 lux,
     * 0.00817207 here, brighter than a sky probe of 0.005, which a dielectric reflects instead.
     */
    @Test
    void aMetalReflectsItsBlockLightWhereThatOutshinesTheSky() {
        Vector3f probe = new Vector3f(0.005f);
        SurfaceLight.Ambient vanilla = SurfaceLight.Ambient.VANILLA;
        assertGrey(0.00817207f, SurfaceLight.environment(probe, vanilla.local(new Vector3f(1), 1)));
        assertGrey(0.005f, SurfaceLight.environment(probe, vanilla.local(new Vector3f(1), 0)));
    }

    /**
     * A torch, emission 14, sheds 1262.665 lumens, 100.47970 candela. One block from its middle that
     * is 100.47970 lux times the window `(1 - (1 / 196.0001)^2)^2 = 0.99994794`, which over the
     * 100 lux of the sun the 0.8 of Java's sky light stands for is 0.80379567. Four blocks off the
     * window is `(1 - (16 / 196.0001)^2)^2 = 0.98671664` and the light a sixteenth of that over 1:
     * 0.04957249. At its radius it gives nothing.
     */
    @Test
    void aPointLightFallsOffByTheInverseSquareToNothingAtItsRadius() {
        assertEquals(0.80379567f, SurfaceLight.pointLight(14, 1), DELTA);
        assertEquals(0.04957249f, SurfaceLight.pointLight(14, 4), DELTA);
        assertEquals(0, SurfaceLight.pointLight(14, 14), DELTA);
        assertEquals(0, SurfaceLight.pointLight(0, 1), DELTA);
    }

    @Test
    void theLightIsTheSunOverheadAtNoonAndTheMoonAtMidnight() {
        assertDirection(0, 1, 0, SurfaceLight.lightDirection(0));
        assertDirection(-0.70710677f, 0.70710677f, 0, SurfaceLight.lightDirection(45));
        assertDirection(0, 1, 0, SurfaceLight.lightDirection(180));
        assertDirection(-0.70710677f, 0.70710677f, 0, SurfaceLight.lightDirection(225));
    }

    /**
     * Under water Bedrock's sky colour is the air's seen through six blocks of water, raised by noon's
     * level: with the air's (0.485016, 0.645495, 1) at scene 06n and Mojang's default water, (0.0831,
     * 0.4939, 0.8606) at noon, as read from the Bedrock client.
     */
    @Test
    void underWaterTheSkysColourIsTheAirsSeenThroughSixBlocksOfWater() {
        Vector3f found = SurfaceLight.Ambient.underWater(new Vector3f(0.485016f, 0.645495f, 1),
            new float[] {0.309041f, 0.0610688f, 0.0411471f});
        assertEquals(0.083125f, found.x, 1e-3f);
        assertEquals(0.49386f, found.y, 1e-3f);
        assertEquals(0.860588f, found.z, 1e-3f);
    }

    private static Vector3f edgeOn(SurfaceLight.Ambient ambient) {
        SurfaceLight.Light around = new SurfaceLight.Light(new Vector3f(0.5f), new Vector3f(1), 0.8f,
            new Vector3f(0.1f), new Vector3f(), new Vector3f(), 128, ambient);
        return SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, new Vector3f(1, 0, 0), 0, 0, 1, around, 0);
    }

    private static void assertColour(float red, float green, float blue, Vector3f lit) {
        assertEquals(red, lit.x, DELTA);
        assertEquals(green, lit.y, DELTA);
        assertEquals(blue, lit.z, DELTA);
    }

    private static void assertGrey(float expected, Vector3f lit) {
        assertEquals(expected, lit.x, DELTA);
        assertEquals(expected, lit.y, DELTA);
        assertEquals(expected, lit.z, DELTA);
    }

    private static void assertDirection(float x, float y, float z, Vector3f found) {
        assertEquals(x, found.x, DELTA);
        assertEquals(y, found.y, DELTA);
        assertEquals(z, found.z, DELTA);
    }

    @Test
    void theSkyProbeFadesAgainstSixteenTimesTheSkyLight() {
        float[][] fadeByLevel = {{11, 0}, {12, 0.26667f}, {13, 0.62222f}, {14, 0.97778f}, {15, 1}};
        for (float[] row : fadeByLevel) {
            float fade = row[1];
            assertEquals(fade * fade * fade * 0.5f, SurfaceLight.skyReflectionWeight(row[0] / 15), 1e-4f,
                "level " + row[0]);
        }
    }
}
