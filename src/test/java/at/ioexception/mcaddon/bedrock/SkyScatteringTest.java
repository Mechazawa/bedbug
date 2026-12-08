package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.util.Json;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bedrock's sky scattering against numbers worked out by hand.
 *
 * Every case is the test pack's whole-world atmosphere: a zenith of `[84, 134, 198]`, a horizon of
 * `#b9c6d8`, blend stops of 0, 0.5, 0.5 and 0.25 and a rayleigh strength of 8, under a white sun of
 * 80 lux and no moon. The exposure shows the log average of the luminance straight up and at the four
 * horizons at 0.32. At noon that average is the zenith's luminance times the horizon's to the fourth,
 * to the fifth root, and the common factor `8 * 80 / 4 pi` of the rayleigh term cancels out of it.
 */
class SkyScatteringTest {
    private static final float CHANNEL = 1 / 255f;
    private static final float[] UP = {0, 1, 0};
    private static final float[] SOUTH = {0, 0, 1};
    private static final float[] EAST = {1, 0, 0};

    private static final LightingDefinition LIGHTING = lighting(80);

    /**
     * With the sun overhead, straight up is the zenith colour brought up to the exposure.
     *
     * The zenith is (0.08866, 0.23840, 0.56471) in linear light, of luminance 0.23012. Each horizon
     * is half lit, at the phase 0.75 against 1.5 overhead, by a blend of luminance 0.36282 (see
     * {@link #theHorizonAcrossTheSunIsHalfLitAndPartlyHorizon}). The exposure gives the zenith
     * `0.32 / (0.23012^0.2 * 0.18141^0.8)`, 1.68202 times its colour, which is sRGB
     * (107.71, 169.81, 249.29): a brighter, deeper blue than the file writes, as Bedrock's noon sky is.
     */
    @Test
    void theZenithAtNoonIsTheFilesZenithExposed() {
        float[] shown = shown(atmosphere(0, 0), UP, 0);

        assertColour(new float[] {107.71f, 169.81f, 249.29f}, shown);
    }

    /**
     * A sky lit by a tenth of the sun is shown as bright as one lit by all of it, because Bedrock
     * exposes its frame by its average, which a low sun lowers along with the sky.
     */
    @Test
    void aDimmerSunIsExposedBackUp() {
        AtmosphereDefinition atmosphere = atmosphere(0, 0);
        LightingDefinition dim = lighting(8);
        LightingDefinition.Orbital sun = dim.sun(0, 0);
        AtmosphereDefinition.Sky sky = atmosphere.at(0, sun, dim.moon(0, 0));
        float[] shown = AtmosphereDefinition.displayed(sky.scatter(UP).total(), sky.exposure());

        assertColour(new float[] {107.71f, 169.81f, 249.29f}, shown);
    }

    /** A sky whose average is under one is exposed as if it were one, so the night stays dark. */
    @Test
    void aSkyLitByAlmostNothingStaysDark() {
        LightingDefinition night = lighting(0.01f);

        assertEquals(0.32f, atmosphere(0, 0).at(0, night.sun(0, 0), night.moon(0, 0)).exposure(), 1e-6f);
    }

    /** Light brighter than the screen shows is scaled down whole, so an orange glow stays orange. */
    @Test
    void lightBrighterThanTheScreenKeepsItsHue() {
        float[] shown = AtmosphereDefinition.displayed(new float[] {4, 1, 0.5f}, 1);

        assertEquals(1, shown[0], 1e-6f);
        assertEquals(AtmosphereDefinition.encoded(0.25f), shown[1], 1e-6f);
        assertEquals(AtmosphereDefinition.encoded(0.125f), shown[2], 1e-6f);
    }

    /**
     * The horizon at noon, at right angles to the sun.
     *
     * The phase is `0.75 * (1 + 0)`, half of the 1.5 straight up. The zenith gives way to the horizon
     * by `(1 - smoothstep(-0.25, 0.5, 0))^3`: a third of the way along, smoothed to 7/27, leaves 20/27
     * cubed, 0.406442. In linear light the zenith is (0.08866, 0.23840, 0.56471) and the horizon
     * (0.48515, 0.56471, 0.68669), so half their mix is (0.12490, 0.18551, 0.30714), which the exposure's
     * 1.68202 makes sRGB (126.41, 151.57, 190.28).
     */
    @Test
    void theHorizonAcrossTheSunIsHalfLitAndPartlyHorizon() {
        float[] shown = shown(atmosphere(0, 0), SOUTH, 0);

        assertColour(new float[] {126.41f, 151.57f, 190.28f}, shown);
    }

    /**
     * Looking at a sun on the horizon, a glare shape of nothing and a sun mie strength of 0.7.
     *
     * The lobe is `0.0361 / 0.01^1.5`, 36.1, and a glare shape of nothing gives it to every horizon.
     * It stands on the horizon colour under `(1 - smoothstep(-0.25, 0.25, 0))^3`, an eighth, and adds
     * `0.125 * 36.1 * 0.7 / 8`, 0.394844 of the horizon, to the rayleigh term. Before the exposure the
     * luminances are 8.79002 straight up, 25.05148 to the north and south and 38.91011 to the east and
     * west, a log average of 24.23016, so the exposure is 0.32 over that, 0.013207. Toward the sun that
     * is sRGB (165.91, 191.54, 231.39), of whose luminance the lobe gives 0.28766.
     */
    @Test
    void theMieLobeBrightensTheHorizonBelowTheSun() {
        AtmosphereDefinition atmosphere = atmosphere(0.7f, 0);
        LightingDefinition.Orbital sun = LIGHTING.sun(0, (float) Math.toRadians(-90));
        AtmosphereDefinition.Sky sky = atmosphere.at(0, sun, LIGHTING.moon(0, 0));
        AtmosphereDefinition.Scattered scattered = sky.scatter(EAST);

        assertColour(new float[] {165.91f, 191.54f, 231.39f},
            AtmosphereDefinition.displayed(scattered.total(), sky.exposure()));
        assertEquals(0.28766f, scattered.mieShare(), 1e-4f);
    }

    /**
     * Halfway between two biomes the sky takes half of each setting, as Bedrock blends a biome's
     * settings by where the camera stands, and the sun's way stays of length one.
     */
    @Test
    void halfwayBetweenTwoSkiesIsHalfOfEachSetting() {
        AtmosphereDefinition.Sky.Blend blend = new AtmosphereDefinition.Sky.Blend();
        blend.add(atmosphere(0, 0).at(0, LIGHTING.sun(0, 0), LIGHTING.moon(0, 0)), 1);
        blend.add(atmosphere(0.7f, 0).at(0, LIGHTING.sun(0, (float) Math.toRadians(-90)), LIGHTING.moon(0, 0)), 1);
        AtmosphereDefinition.Sky halfway = blend.result();

        assertEquals(0.35f, halfway.terms()[1], 1e-6f);
        assertEquals(8, halfway.terms()[0], 1e-6f);
        assertEquals((float) Math.sqrt(0.5), halfway.sun().direction()[0], 1e-6f);
        assertEquals((float) Math.sqrt(0.5), halfway.sun().direction()[1], 1e-6f);
        assertEquals(80, halfway.sun().intensity(), 1e-6f);
    }

    /** A sun at -90 degrees stands on the eastern horizon, where Java draws it. */
    @Test
    void theSunStandsWhereJavaDrawsIt() {
        float[] direction = LIGHTING.sun(0, (float) Math.toRadians(-90)).direction();

        assertEquals(1, direction[0], 1e-6f);
        assertEquals(0, direction[1], 1e-6f);
        assertEquals(0, direction[2], 1e-6f);
    }

    /** Edges given the wrong way round turn the blend over, as GLSL's smoothstep does. */
    @Test
    void reversedEdgesTurnTheBlendOver() {
        assertEquals(1 - AtmosphereDefinition.smoothstep(0, 1, 0.25f),
            AtmosphereDefinition.smoothstep(1, 0, 0.25f), 1e-6f);
    }

    private static float[] shown(AtmosphereDefinition atmosphere, float[] view, float sunAngle) {
        LightingDefinition.Orbital sun = LIGHTING.sun(0, sunAngle);
        LightingDefinition.Orbital moon = LIGHTING.moon(0, 0);
        AtmosphereDefinition.Sky sky = atmosphere.at(0, sun, moon);
        return AtmosphereDefinition.displayed(sky.scatter(view).total(), sky.exposure());
    }

    private static LightingDefinition lighting(float lux) {
        return LightingDefinition.tryFrom(Json.parse("""
            {
              "minecraft:lighting_settings": {
                "description": {"identifier": "minecraft:default_lighting"},
                "directional_lights": {"orbital": {"sun": {"illuminance": %s}}}
              }
            }
            """.formatted(lux)).getAsJsonObject());
    }

    private static AtmosphereDefinition atmosphere(float sunMie, float glare) {
        return AtmosphereDefinition.tryFrom(Json.parse("""
            {
              "minecraft:atmosphere_settings": {
                "description": {"identifier": "minecraft:default_atmospherics"},
                "sky_zenith_color": [84, 134, 198],
                "sky_horizon_color": "#b9c6d8",
                "horizon_blend_stops": {"min": 0.0, "start": 0.5, "mie_start": 0.5, "max": 0.25},
                "rayleigh_strength": 8.0,
                "sun_mie_strength": %s,
                "moon_mie_strength": 0.0,
                "sun_glare_shape": %s
              }
            }
            """.formatted(sunMie, glare)).getAsJsonObject());
    }

    private static void assertColour(float[] expected, float[] shown) {
        for (int channel = 0; channel < 3; channel++) {
            assertEquals(expected[channel] / 255, shown[channel], CHANNEL / 50, "channel " + channel);
        }
    }
}
