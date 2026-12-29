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
    private static final Vector3f PLAINS = SurfaceLight.Ambient.skyColour(0.8f);
    private static final float DELTA = 1e-5f;
    private static final Vector3f OUT = new Vector3f(0, 0, 1);
    private static final SurfaceLight.Scattering NONE = SurfaceLight.Scattering.NONE;
    private static final SurfaceLight.Light OPEN = new SurfaceLight.Light(new Vector3f(1), new Vector3f(1), 1,
        new Vector3f(), new Vector3f(), new Vector3f(), 128, SurfaceLight.Ambient.VANILLA);

    /**
     * The probe keeps the whole sky upward and at the horizon, a quarter straight down, and between them
     * on a side face its row's share: 30 degrees down lies `(1 - tan 30) / 2` up the face, 0.4226 of the
     * way to the horizon row, and 45 degrees down is at the downward face's edge.
     */
    @Test
    void theProbeFadesBelowTheHorizonByItsFacesRow() {
        assertEquals(1, SurfaceLight.probeFade(new Vector3f(0, 1, 0)), DELTA);
        assertEquals(1, SurfaceLight.probeFade(new Vector3f(1, 0, 0)), DELTA);
        assertEquals(0.25f, SurfaceLight.probeFade(new Vector3f(0, -1, 0)), DELTA);
        float thirty = (float) Math.toRadians(30);
        assertEquals(0.4226497f, SurfaceLight.probeFade(new Vector3f(0, -(float) Math.sin(thirty),
            (float) Math.cos(thirty))), DELTA);
        assertEquals(0.25f, SurfaceLight.probeFade(new Vector3f(0.7071068f, -0.7071068f, 0)), DELTA);
    }

    /** Grey at half, lit head on: 0.8 x (0.96 x 0.5 + 0.04 x 0.24994376), plus half the ambient light. */
    @Test
    void litHeadOnARoughDielectricTakesTheSunAndTheAmbientLight() {
        assertColour(0.5407299f, 0.5980999f, 0.7062203f,
            SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, OUT, 0, 0, 1, NONE, OPEN, 0));
    }

    /** Lit edge on, the sun adds nothing, and half the ambient light is left. */
    @Test
    void litEdgeOnASurfaceTakesOnlyTheAmbientLight() {
        assertColour(0.1487317f, 0.2061017f, 0.3142221f,
            SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, new Vector3f(1, 0, 0), 0, 0, 1, NONE, OPEN, 0));
    }

    /** Seen from behind, the ambient specular reads the split sum at a facing of nought, a number. */
    @Test
    void seenFromBehindASurfaceStillTakesItsLight() {
        Vector3f lit = SurfaceLight.shade(new Vector3f(0.5f), OUT, new Vector3f(0.6f, 0, -0.8f), OUT, 0, 0, 1, NONE,
            OPEN, 0);
        assertTrue(lit.isFinite() && lit.x > 0, () -> "seen from behind the surface is lit " + lit);
    }

    /**
     * A texel scattering all the light it takes, lit head on: its diffuse cosine is
     * (1 + 0.307) / 1.307^2 = 0.7651109 where Lambert's is 1, so the head on case loses
     * 0.8 x 0.96 x 0.5 x (1 - 0.7651109) = 0.0901974.
     */
    @Test
    void aScatteringTexelLitHeadOnWrapsItsDiffuseLight() {
        assertColour(0.4505325f, 0.5079025f, 0.6160229f,
            SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, OUT, 0, 0, 1, new SurfaceLight.Scattering(1, 1), OPEN, 0));
    }

    /**
     * Lit edge on, a whole share takes 0.307 / 1.708249 = 0.1797162 from the front, times 1 - F, and as
     * much from behind. F at a half vector 45 degrees off the view is 0.04 + 0.96 (1 - cos 45)^5 =
     * 0.0420693, so the sun adds 0.8 x 0.5 x 0.1797162 x (2 - 0.0420693) = 0.1407487.
     */
    @Test
    void aScatteringTexelLitEdgeOnTakesTheWrapFromBothSides() {
        assertColour(0.2894804f, 0.3468504f, 0.4549708f, SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT,
            new Vector3f(1, 0, 0), 0, 0, 1, new SurfaceLight.Scattering(1, 1), OPEN, 0));
    }

    /**
     * Lit from behind at a cosine of -0.8, the front takes nothing and a whole share lets through
     * (0.307 + 0.8) / 1.708249 = 0.6480320 of the light, 0.8 x 0.5 x 0.6480320 = 0.2592128 here, a
     * quarter of that at a transmission of a quarter, and nothing with no share.
     */
    @Test
    void aScatteringTexelLetsTheLightFromBehindThroughAsFarAsItsTransmissionSays() {
        Vector3f behind = new Vector3f(0.6f, 0, -0.8f);
        assertColour(0.4079445f, 0.4653145f, 0.5734349f, SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, behind,
            0, 0, 1, new SurfaceLight.Scattering(1, 1), OPEN, 0));
        assertColour(0.2135349f, 0.2709049f, 0.3790253f, SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, behind,
            0, 0, 1, new SurfaceLight.Scattering(1, 0.25f), OPEN, 0));
        assertColour(0.1487317f, 0.2061017f, 0.3142221f, SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, behind,
            0, 0, 1, new SurfaceLight.Scattering(0, 1), OPEN, 0));
    }

    /**
     * A glowing texel adds its whole albedo times the emissive channel and 64 pi lux, a lux being
     * 0.8 pi / 100 here: 0.5 x 0.512 pi^2 = 2.5266187.
     */
    @Test
    void anEmissiveTexelAddsItsAlbedo() {
        assertColour(0.5407299f + 2.5266187f, 0.5980999f + 2.5266187f, 0.7062203f + 2.5266187f,
            SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, OUT, 0, 1, 1, NONE, OPEN, 0));
    }

    /**
     * The glow mixes the albedo toward its Rec. 709 luminance by the desaturation before it is
     * weighed by the emissive channel. For (0.8, 0.2, 0) the luminance is 0.17008 + 0.14304 =
     * 0.31312, so at 0.5 the glow is (0.55656, 0.25656, 0.15656), at an emissive of 0.5 half of that, and
     * in linear light here 0.512 pi^2 times that.
     */
    @Test
    void anEmissiveTexelsGlowIsDesaturatedTowardItsLuminance() {
        Vector3f glow = SurfaceLight.emission(new Vector3f(0.8f, 0.2f, 0), 0.5f, 0.5f);
        assertEquals(1.40621f, glow.x, DELTA);
        assertEquals(0.64823f, glow.y, DELTA);
        assertEquals(0.39557f, glow.z, DELTA);
        Vector3f unchanged = SurfaceLight.emission(new Vector3f(0.8f, 0.2f, 0), 0.5f, 0);
        assertEquals(2.02129f, unchanged.x, DELTA);
        assertEquals(0, unchanged.z, DELTA);
    }

    @Test
    void theDesaturationReachesTheShadedLight() {
        Vector3f albedo = new Vector3f(0.8f, 0.2f, 0);
        Vector3f plain = SurfaceLight.shade(albedo, OUT, OUT, OUT, 0, 1, 1, NONE, OPEN, 0);
        Vector3f grey = SurfaceLight.shade(albedo, OUT, OUT, OUT, 0, 1, 1, NONE, OPEN, 0.5f);
        assertEquals(plain.x + (0.55656f - 0.8f) * 5.0532375f, grey.x, 2e-5f);
        assertEquals(plain.z + 0.15656f * 5.0532375f, grey.z, 2e-5f);
    }

    /**
     * A metal has no diffuse term and reflects the sun in its own colour, 0.8 x 0.24994376 of it. With
     * a black sky its ambient specular is only the floor's 0.02 lux, 0.00050265, times the split sum of
     * about 0.337, under 2e-4 in all.
     */
    @Test
    void aMetalReflectsInItsOwnColour() {
        Vector3f lit = SurfaceLight.shade(new Vector3f(1, 0.5f, 0), OUT, OUT, OUT, 1, 0, 1, NONE, OPEN, 0);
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
        assertColour(0.0815058f, 0.1102184f, 0.1643305f, edgeOn(new SurfaceLight.Ambient(PLAINS, 25.005f, 1,
            new Vector3f(1), 0.02f, 15 / 16f)));
        assertColour(0.0558050f, 0.0746040f, 0.1100329f, edgeOn(new SurfaceLight.Ambient(PLAINS, 25.005f, 1,
            new Vector3f(1), 0.02f, 0)));
    }

    /** The sky's share at full sky light is its colour times its strength: 7.505550 lux. */
    @Test
    void theSkysShareIsItsColourTimesItsStrength() {
        Vector3f found = new SurfaceLight.Ambient(PLAINS, 7.50555f, 1, new Vector3f(1), 0.037f, 1)
            .diffuse(1, new Vector3f());
        assertColour(0.0892872f, 0.1237278f, 0.1886350f, found);
    }

    /**
     * Where neither the sky nor a block reaches, the floor is the ambient colour as its bytes over 255,
     * not decoded, times its lux: (128, 64, 32) at 0.037 lux.
     */
    @Test
    void theFloorIsTheAmbientColourAsWrittenTimesItsLux() {
        Vector3f found = new SurfaceLight.Ambient(PLAINS, 25.005f, 1, new Vector3f(128, 64, 32).div(255), 0.037f, 1)
            .diffuse(0, new Vector3f());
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
     * A torch, emission 14, has an intensity of 4 pi 14^2 = 2463.0086 lux a block off (FINDINGS-RE
     * 117.6.2). One block from its middle the window `(1 - (1 / 2463.0086)^2)^2` is all but 1, which over
     * the 100 lux of the sun the 0.8 of Java's sky light stands for is 19.704063. Four blocks off the
     * window is `(1 - (16 / 2463.0086)^2)^2 = 0.99991562` and the light a sixteenth of that over 1:
     * 1.2314004. Fourteen blocks off, past where Java's light reaches, it still gives 0.0992618, and at
     * its radius of sqrt(2463.0086) = 49.6287 blocks nothing. Half a block off, where a torch on a floor
     * meets the floor under it, it gives what it gives a block off, not four times that.
     */
    @Test
    void aPointLightFallsOffByTheInverseSquareToNothingAtItsRadius() {
        assertEquals(19.704063f, SurfaceLight.pointLight(14, new Vector3f(1, 0, 0)), 2e-4f);
        assertEquals(19.704063f, SurfaceLight.pointLight(14, new Vector3f(0, -0.5f, 0)), 2e-4f);
        assertEquals(1.2314004f, SurfaceLight.pointLight(14, new Vector3f(0, 0, 4)), 2e-5f);
        assertEquals(0.0992618f, SurfaceLight.pointLight(14, new Vector3f(14, 0, 0)), 2e-6f);
        assertEquals(0, SurfaceLight.pointLight(14, new Vector3f(49.63f, 0, 0)), DELTA);
        assertEquals(0, SurfaceLight.pointLight(0, new Vector3f(1, 0, 0)), DELTA);
    }

    /**
     * A point light falls off by the Manhattan distance (FINDINGS-RE 14.3, 116.4.7 and 117.6.6): a point
     * two blocks east and two north of a torch takes what a point four blocks east does, and one 25
     * blocks east and 25 north, 35.4 blocks off in a straight line and inside the torch's reach of 49.6
     * blocks, takes nothing.
     */
    @Test
    void aPointLightFallsOffByTheManhattanDistance() {
        assertEquals(1.2314004f, SurfaceLight.pointLight(14, new Vector3f(2, 0, -2)), 2e-5f);
        assertEquals(0, SurfaceLight.pointLight(14, new Vector3f(25, 0, -25)), DELTA);
    }

    @Test
    void theLightIsTheSunOverheadAtNoonAndTheMoonAtMidnight() {
        assertDirection(0, 1, 0, SurfaceLight.lightDirection(0));
        assertDirection(-0.70710677f, 0.70710677f, 0, SurfaceLight.lightDirection(45));
        assertDirection(0, 1, 0, SurfaceLight.lightDirection(180));
        assertDirection(-0.70710677f, 0.70710677f, 0, SurfaceLight.lightDirection(225));
    }

    /**
     * The sky ambient's colour is the classic sky colour of the camera biome's temperature, as the
     * Bedrock client 1.26.65.1 uploads it: plains at 0.8 give (0.473333, 0.655918, 1), and 0.17 gives
     * (0.494339, 0.63777, 1).
     */
    @Test
    void theSkyAmbientIsTheSkyColourOfTheTemperature() {
        assertColour(0.473333f, 0.655918f, 1, PLAINS);
        assertColour(0.494339f, 0.637781f, 1, SurfaceLight.Ambient.skyColour(0.17f));
    }

    /**
     * Under water Bedrock's sky colour is the water fog colour in force, pushed toward its own hue by
     * the eye's light: at level 15 by day the ocean's #1165b0, the river's #0084FF and the swamp's
     * #232317 give (0.083125, 0.49386, 0.860588), (0, 0.517647, 1) and (0.611765, 0.611765, 0.402017),
     * as read from the Bedrock client.
     */
    @Test
    void underWaterTheSkysColourIsTheWaterFogColourAtFullLight() {
        assertColour(0.083125f, 0.49386f, 0.860588f,
            settledUnderWater(bytes(0x11, 0x65, 0xb0), 15, 0, 0));
        assertColour(0, 0.517647f, 1, settledUnderWater(bytes(0x00, 0x84, 0xff), 15, 0, 0));
        assertColour(0.611765f, 0.611765f, 0.402017f,
            settledUnderWater(bytes(0x23, 0x23, 0x17), 15, 0, 0));
    }

    /**
     * In shade the colour darkens with the eye's sky light and keeps its hue: in the beach's #157cab
     * at pair 21's camera, five levels from a shaft, (0.0599, 0.3536, 0.4876), and at levels 1 and 0
     * (0.047832, 0.282438, 0.389490) and (0.047163, 0.278485, 0.384039), as read from the Bedrock
     * client.
     */
    @Test
    void underWaterTheSkysColourDarkensWithTheEyesSkyLight() {
        Vector3f beach = bytes(0x15, 0x7c, 0xab);
        Vector3f camera = settledUnderWater(beach, 5, 0, 0);
        assertEquals(0.0599f, camera.x, 1e-4f);
        assertEquals(0.3536f, camera.y, 1e-4f);
        assertEquals(0.4876f, camera.z, 1e-4f);
        assertColour(0.047832f, 0.282438f, 0.389490f, settledUnderWater(beach, 1, 0, 0));
        assertColour(0.047163f, 0.278485f, 0.384039f, settledUnderWater(beach, 0, 0, 0));
    }

    /**
     * Block light brightens the colour where it is above the sky light, and the night darkens it: a sea
     * lantern's 13 at sky level 0 gives the river's colour a brightest channel of 0.823491, and the
     * river at level 15 reads 0.890109 at 12250 and 0.561058 at night.
     */
    @Test
    void underWaterTheSkysColourFollowsBlockLightAndTheNight() {
        Vector3f river = bytes(0x00, 0x84, 0xff);
        assertEquals(0.823491f, settledUnderWater(river, 0, 13, 0).z, DELTA);
        assertEquals(0.890109f, settledUnderWater(river, 15, 0,
            SurfaceLight.Ambient.skyDarkening(12250)).z, DELTA);
        assertEquals(0.561058f, settledUnderWater(river, 15, 0,
            SurfaceLight.Ambient.skyDarkening(18000)).z, DELTA);
    }

    /** The sky darkening steps by whole levels at the times Bedrock was read at, floor rather than round. */
    @Test
    void theSkyDarkeningStepsAtTheTimesBedrockSteps() {
        assertEquals(0, SurfaceLight.Ambient.skyDarkening(12000));
        assertEquals(1, SurfaceLight.Ambient.skyDarkening(12100));
        assertEquals(3, SurfaceLight.Ambient.skyDarkening(12500));
        assertEquals(6, SurfaceLight.Ambient.skyDarkening(13000));
        assertEquals(9, SurfaceLight.Ambient.skyDarkening(13500));
        assertEquals(11, SurfaceLight.Ambient.skyDarkening(13750));
        assertEquals(1, SurfaceLight.Ambient.skyDarkening(23900));
    }

    /**
     * A black water fog colour gives black whatever the light, and a colour of almost nothing is still
     * pushed toward its own hue: #010203 at sky levels 5 and 15 reads (0.062890, 0.125781, 0.188671)
     * and (0.185097, 0.370196, 0.555294), as read from the Bedrock client.
     */
    @Test
    void underWaterABlackFogColourGivesBlack() {
        assertColour(0, 0, 0, settledUnderWater(bytes(0, 0, 0), 15, 0, 0));
        assertColour(0, 0, 0, settledUnderWater(bytes(0, 0, 0), 5, 0, 0));
        assertColour(0.062890f, 0.125781f, 0.188671f, settledUnderWater(bytes(1, 2, 3), 5, 0, 0));
        assertColour(0.185097f, 0.370196f, 0.555294f, settledUnderWater(bytes(1, 2, 3), 15, 0, 0));
    }

    static Vector3f settledUnderWater(Vector3f fogColour, int skyLevel, int blockLevel, int darkening) {
        return SurfaceLight.Ambient.underWater(fogColour,
            SurfaceLight.Ambient.underWaterBrightness(skyLevel, blockLevel, darkening),
            SurfaceLight.Ambient.underWaterPush(skyLevel, darkening));
    }

    static Vector3f bytes(int red, int green, int blue) {
        return new Vector3f(red, green, blue).div(255);
    }

    private static Vector3f edgeOn(SurfaceLight.Ambient ambient) {
        SurfaceLight.Light around = new SurfaceLight.Light(new Vector3f(0.5f), new Vector3f(1), 0.8f,
            new Vector3f(0.1f), new Vector3f(), new Vector3f(), 128, ambient);
        return SurfaceLight.shade(new Vector3f(0.5f), OUT, OUT, new Vector3f(1, 0, 0), 0, 0, 1, NONE, around, 0);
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
            assertEquals(fade * fade * fade * 0.5f, SurfaceLight.skyReflectionWeight(row[0] / 15, 1), 1e-4f,
                "level " + row[0]);
        }
    }
}
