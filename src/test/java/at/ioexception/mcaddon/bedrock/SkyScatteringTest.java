package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.util.Json;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bedrock's sky scattering against numbers worked out by hand.
 *
 * Every case is the test pack's whole-world atmosphere: a zenith of `[84, 134, 198]`, a horizon of
 * `#b9c6d8`, blend stops of 0, 0.5, 0.5 and 0.25 and a rayleigh strength of 8, under a white sun of
 * 80 lux and no moon. The exposure is then `4 pi / (8 * 1.5 * 80)`, which shows the zenith straight
 * up at noon as the file writes it.
 */
class SkyScatteringTest {
    private static final float CHANNEL = 1 / 255f;
    private static final float[] UP = {0, 1, 0};
    private static final float[] SOUTH = {0, 0, 1};
    private static final float[] EAST = {1, 0, 0};

    private static final LightingDefinition LIGHTING = LightingDefinition.tryFrom(Json.parse("""
        {
          "minecraft:lighting_settings": {
            "description": {"identifier": "minecraft:default_lighting"},
            "directional_lights": {"orbital": {"sun": {"illuminance": 80.0}}}
          }
        }
        """).getAsJsonObject());

    /** With the sun overhead, straight up shows the zenith colour itself. */
    @Test
    void theZenithAtNoonIsTheFilesZenith() {
        float[] shown = shown(atmosphere(0, 0), UP, 0);

        assertColour(new float[] {84, 134, 198}, shown);
    }

    /**
     * The horizon at noon, at right angles to the sun.
     *
     * The phase is `0.75 * (1 + 0)` against the 1.5 the exposure is set by, so half. The zenith gives
     * way to the horizon by `(1 - smoothstep(-0.25, 0.5, 0))^3`: a third of the way along, smoothed to
     * 7/27, leaves 20/27 cubed, 0.406442. In linear light the zenith is (0.08866, 0.23840, 0.56471) and
     * the horizon (0.48515, 0.56471, 0.68669), so half their mix is (0.12490, 0.18551, 0.30714), which
     * is sRGB (99.05, 119.31, 150.48).
     */
    @Test
    void theHorizonAcrossTheSunIsHalfLitAndPartlyHorizon() {
        float[] shown = shown(atmosphere(0, 0), SOUTH, 0);

        assertColour(new float[] {99.05f, 119.31f, 150.48f}, shown);
    }

    /**
     * Looking at a sun on the horizon, a glare shape of nothing and a sun mie strength of 0.7.
     *
     * The lobe is `0.0361 / 0.01^1.5`, 36.1. The mie term stands on the horizon colour under
     * `(1 - smoothstep(-0.25, 0.25, 0))^3`, an eighth, so after the exposure it adds
     * `0.125 * 36.1 * 80 * 0.7 / (8 * 1.5 * 80)`, 0.263229 of the horizon, to a rayleigh term at its full
     * phase. That is sRGB (165.25, 190.78, 230.48), of whose luminance the lobe gives 0.28766.
     */
    @Test
    void theMieLobeBrightensTheHorizonBelowTheSun() {
        AtmosphereDefinition atmosphere = atmosphere(0.7f, 0);
        LightingDefinition.Orbital sun = LIGHTING.sun(0, (float) Math.toRadians(-90));
        AtmosphereDefinition.Scattered scattered = atmosphere.scatter(0, EAST, sun, LIGHTING.moon(0, 0));

        assertColour(new float[] {165.25f, 190.78f, 230.48f},
            AtmosphereDefinition.displayed(scattered.total(), atmosphere.exposure(LIGHTING)));
        assertEquals(0.28766f, scattered.mieShare(), 1e-4f);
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
        return AtmosphereDefinition.displayed(atmosphere.scatter(0, view, sun, LIGHTING.moon(0, 0)).total(),
            atmosphere.exposure(LIGHTING));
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
