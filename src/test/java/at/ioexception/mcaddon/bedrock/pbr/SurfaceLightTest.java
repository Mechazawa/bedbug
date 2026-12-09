package at.ioexception.mcaddon.bedrock.pbr;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The light a texel reflects, against numbers worked out by hand.
 *
 * Every case but the last looks straight at a surface under a full sky and no block light. There the
 * GGX distribution of a fully rough surface is `1 / pi`, Smith's shadowing is `(1 / 1.0001)^2`, so
 * the specular term is `F * 0.99980003 / 4.0001 = F * 0.24994376`, and the ambient light is 0.2.
 */
class SurfaceLightTest {
    private static final float DELTA = 1e-5f;
    private static final Vector3f OUT = new Vector3f(0, 0, 1);
    private static final Vector3f FULL_SKY = new Vector3f(1);
    private static final Vector3f NO_BLOCK_LIGHT = new Vector3f(0);

    /** Grey at half, lit head on: 0.8 x (0.96 x 0.5 + 0.04 x 0.24994376), plus 0.2 x 0.5 + 0.04 x 0.2. */
    @Test
    void litHeadOnARoughDielectricTakesTheSunAndTheAmbientLight() {
        assertGrey(0.4999982f, SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, OUT, 0, 0, 1,
            FULL_SKY, NO_BLOCK_LIGHT, 0));
    }

    /** Lit edge on, the sun adds nothing, and 0.2 x 0.5 + 0.04 x 0.2 is left. */
    @Test
    void litEdgeOnASurfaceTakesOnlyTheAmbientLight() {
        assertGrey(0.108f, SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, new Vector3f(1, 0, 0), 0, 0, 1,
            FULL_SKY, NO_BLOCK_LIGHT, 0));
    }

    /** A glowing texel adds its whole albedo times the emissive channel. */
    @Test
    void anEmissiveTexelAddsItsAlbedo() {
        assertGrey(0.4999982f + 0.5f, SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, OUT, 0, 1, 1,
            FULL_SKY, NO_BLOCK_LIGHT, 0));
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
        Vector3f plain = SurfaceLight.shade(albedo, OUT, OUT, OUT, 0, 1, 1, FULL_SKY, NO_BLOCK_LIGHT, 0);
        Vector3f grey = SurfaceLight.shade(albedo, OUT, OUT, OUT, 0, 1, 1, FULL_SKY, NO_BLOCK_LIGHT, 0.5f);
        assertEquals(plain.x - 0.8f + 0.55656f, grey.x, DELTA);
        assertEquals(plain.z - 0f + 0.15656f, grey.z, DELTA);
    }

    /**
     * A metal has no diffuse term and reflects in its own colour: 0.8 x 0.24994376 of the sun and all
     * of the 0.2 of ambient light, 0.39995501 of the albedo in all.
     */
    @Test
    void aMetalReflectsInItsOwnColour() {
        Vector3f lit = SurfaceLight.shade(new Vector3f(1, 0.5f, 0), OUT, OUT, OUT, 1, 0, 1,
            FULL_SKY, NO_BLOCK_LIGHT, 0);
        assertEquals(0.39995501f, lit.x, DELTA);
        assertEquals(0.19997750f, lit.y, DELTA);
        assertEquals(0, lit.z, DELTA);
    }

    /**
     * Block light brighter than the ambient share of the sky stands in for it: the sun is 0.8 x 0.5,
     * the ambient light 0.5, so 0.4 x 0.48999775 + 0.5 x 0.5 + 0.04 x 0.5.
     */
    @Test
    void blockLightBrighterThanTheSkysShareIsTheAmbientLight() {
        assertGrey(0.4659991f, SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, OUT, 0, 0, 1,
            new Vector3f(0.5f), new Vector3f(0.5f), 0));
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
}
