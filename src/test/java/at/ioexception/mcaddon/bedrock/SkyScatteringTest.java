package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.util.Json;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bedrock's sky scattering against numbers worked out by hand.
 *
 * Every case is the test pack's whole-world atmosphere: a zenith of `[84, 134, 198]`, a horizon of
 * `#b9c6d8`, blend stops of 0, 0.5, 0.5 and 0.25 and a rayleigh strength of 8, under a white sun of
 * 80 lux and no moon. A colour is read as its bytes over 255 to the power 2.2, as Bedrock uploads a
 * sky colour. The light is exposed by `0.18` over the log average of the luminance straight
 * up and at the four horizons, held between 1 and Bedrock's top clamp of 2, and shown through
 * `generic`, whose curve over the brightest channel `x` is `x / (0.997265 x + 1.36752)`, the other
 * channels keeping their ratio to it, mixed toward white by the curve's output to the 25th power.
 * At noon the average is the zenith's luminance times the horizon's to the fourth, to the fifth root.
 */
class SkyScatteringTest {
    private static final float CHANNEL = 1 / 255f;
    private static final float[] UP = {0, 1, 0};
    private static final float[] SOUTH = {0, 0, 1};
    private static final float[] EAST = {1, 0, 0};

    private static final LightingDefinition LIGHTING = lighting(80);

    /**
     * With the sun overhead, straight up is the zenith colour lit at the full phase of 1.5.
     *
     * The zenith is (0.08690, 0.24280, 0.57316) in linear light, of luminance 0.23351, times
     * `8 * 80 / 4 pi`. Each horizon is half lit, at the phase 0.75 against 1.5 overhead, by a blend of
     * luminance 0.36823 (see {@link #theHorizonAcrossTheSunIsHalfLitAndPartlyHorizon}), so the average
     * is 14.75000, over the clamp, and the exposure 0.09. The curve makes the zenith sRGB
     * (94.40, 152.29, 223.80): a deeper blue than the file writes, as Bedrock's noon sky is.
     */
    @Test
    void theZenithAtNoonIsTheFilesZenithExposed() {
        float[] shown = shown(atmosphere(0, 0), UP, 0);

        assertColour(new float[] {94.40f, 152.29f, 223.80f}, shown);
    }

    /**
     * A sky lit by a tenth of the sun is exposed back up as far as its average allows: 1.47500, under
     * the top clamp, gives an exposure of 0.122034, so the zenith is darker than at noon by the part of
     * the tenth the clamp holds back.
     */
    @Test
    void aDimmerSunIsExposedBackUpWithinTheClamp() {
        LightingDefinition dim = lighting(8);
        AtmosphereDefinition.Sky sky = atmosphere(0, 0).at(0, dim.sun(0, 0), dim.moon(0, 0));

        assertColour(new float[] {58.23f, 96.83f, 144.54f},
            AtmosphereDefinition.displayed(sky.scatter(UP).total(), sky.exposure()));
    }

    /**
     * While it rains the zenith and the horizon are both one grey, `rain_sky_color`'s 103 decoded,
     * 0.136099 as Bedrock uploads it, or at full thunder 64, 0.047776, and the sun's colour goes by the
     * weather weight toward that grey's bytes over 255, its lux kept. Once the rain has stopped the sky is
     * the atmospherics' again, and the sun's colour still on its way back goes toward their zenith's
     * bytes, [84, 134, 198].
     */
    @Test
    void weatherTurnsTheSkyToItsGrey() {
        AtmosphereDefinition.Sky clear = atmosphere(0, 0).at(0, LIGHTING.sun(0, 0), LIGHTING.moon(0, 0));
        AtmosphereDefinition.Sky rain = clear.weathered(true, 0, 1);
        assertEquals(0.136099f, rain.zenith()[2], 1e-5f);
        assertEquals(0.136099f, rain.horizon()[0], 1e-5f);
        assertEquals(103 / 255f, rain.sun().colour()[1], 1e-5f);
        assertEquals(80, rain.sun().intensity(), 1e-6f);
        assertEquals(0.047776f, clear.weathered(true, 1, 1).zenith()[1], 1e-5f);
        AtmosphereDefinition.Sky clearing = clear.weathered(false, 0, 0.5f);
        assertEquals(clear.zenith()[2], clearing.zenith()[2], 1e-6f);
        assertEquals((1 + 198 / 255f) / 2, clearing.sun().colour()[2], 1e-4f);
    }

    /** A sky whose average is under one is exposed as if it were one, so the night stays dark. */
    @Test
    void aSkyLitByAlmostNothingStaysDark() {
        LightingDefinition night = lighting(0.01f);

        assertEquals(0.18f, atmosphere(0, 0).at(0, night.sun(0, 0), night.moon(0, 0)).exposure(), 1e-6f);
    }

    /**
     * Light past the top of the curve keeps its hue: (4, 1, 0.5) is mapped by its red, 4 to 0.74675,
     * and the other two keep their quarter and eighth of it, the white mixed in being 0.00068.
     */
    @Test
    void lightBrighterThanTheScreenKeepsItsHue() {
        float[] shown = AtmosphereDefinition.displayed(new float[] {4, 1, 0.5f}, 1);

        assertEquals(0.87913f, shown[0], 1e-4f);
        assertEquals(0.46949f, shown[1], 1e-4f);
        assertEquals(0.33802f, shown[2], 1e-4f);
    }

    /**
     * The horizon at noon, at right angles to the sun.
     *
     * The phase is `0.75 * (1 + 0)`, half of the 1.5 straight up. The zenith gives way to the horizon
     * by `(1 - smoothstep(-0.25, 0.5, 0))^3`: a third of the way along, smoothed to 7/27, leaves 20/27
     * cubed, 0.406442. In linear light the zenith is (0.08690, 0.24280, 0.57316) and the horizon
     * (0.49362, 0.57316, 0.69408), so half their mix is (0.12610, 0.18853, 0.31115) of the zenith's
     * factor, which the exposure and the curve make sRGB (136.37, 163.80, 205.09).
     */
    @Test
    void theHorizonAcrossTheSunIsHalfLitAndPartlyHorizon() {
        float[] shown = shown(atmosphere(0, 0), SOUTH, 0);

        assertColour(new float[] {136.37f, 163.80f, 205.09f}, shown);
    }

    /**
     * Looking at a sun on the horizon, a glare shape of nothing and a sun mie strength of 0.7.
     *
     * The lobe is `0.0361 / 0.01^1.5`, 36.1, and a glare shape of nothing gives it to every horizon.
     * It stands on the horizon colour under `(1 - smoothstep(-0.25, 0.25, 0))^3`, an eighth, and adds
     * `0.125 * 36.1 * 0.7 / 8`, 0.394844 of the horizon, to the rayleigh term. The log average is then
     * 24.59148, over the top clamp of 2, so the exposure is 0.09. Toward the sun that is sRGB
     * (166.28, 192.15, 231.58), of whose luminance the lobe gives 0.28769.
     */
    @Test
    void theMieLobeBrightensTheHorizonBelowTheSun() {
        AtmosphereDefinition atmosphere = atmosphere(0.7f, 0);
        LightingDefinition.Orbital sun = LIGHTING.sun(0, (float) Math.toRadians(-90));
        AtmosphereDefinition.Sky sky = atmosphere.at(0, sun, LIGHTING.moon(0, 0));
        AtmosphereDefinition.Scattered scattered = sky.scatter(EAST);

        assertColour(new float[] {166.28f, 192.15f, 231.58f},
            AtmosphereDefinition.displayed(scattered.total(), sky.exposure()));
        assertEquals(0.28769f, scattered.mieShare(), 1e-4f);
    }

    /**
     * The mie lobe is coloured by the sun's colour as the file's bytes over 255, which Bedrock uploads
     * undecoded: a sun of `[255, 128, 0]` leaves the lobe's green at 128/255 of its red, against the
     * horizon's own green over red.
     */
    @Test
    void theMieLobeTakesTheSunsColourUndecoded() {
        LightingDefinition orange = LightingDefinition.tryFrom(Json.parse("""
            {
              "minecraft:lighting_settings": {
                "description": {"identifier": "minecraft:default_lighting"},
                "directional_lights": {"orbital": {"sun": {"illuminance": 80, "color": [255, 128, 0]}}}
              }
            }
            """).getAsJsonObject());
        AtmosphereDefinition.Sky sky = atmosphere(0.7f, 0).at(0, orange.sun(0, (float) Math.toRadians(-90)),
            orange.moon(0, 0));
        float[] mie = sky.scatter(EAST).mie();
        float[] horizon = sky.horizon();

        assertEquals(horizon[1] / horizon[0] * 128 / 255, mie[1] / mie[0], 1e-5f);
        assertEquals(0, mie[2], 1e-9f);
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

    /**
     * Under water Bedrock fogs toward its sky's horizon, (0, 0.8, 0.8), times the whole-world ambient
     * illuminance: (0, 0.016, 0.016) under Mojang's 0.02 lux, and a file stating 0.05 lux fogs toward
     * (0, 0.04, 0.04).
     */
    @Test
    void theUndergroundFogUnderWaterIsTheHorizonTimesTheWholeWorldAmbient() {
        AtmosphereDefinition.Sky underWater = AtmosphereDefinition.Sky.underWater(LIGHTING.sun(0, 0),
            LIGHTING.moon(0, 0));
        float[] mojangs = underWater.undergroundFog(0.02f);
        float[] stated = underWater.undergroundFog(ambientLighting(0.05f).ambient(0).illuminance());
        float[] expectedMojangs = {0, 0.016f, 0.016f};
        float[] expectedStated = {0, 0.04f, 0.04f};
        for (int channel = 0; channel < 3; channel++) {
            assertEquals(expectedMojangs[channel], mojangs[channel], 1e-6f, "channel " + channel);
            assertEquals(expectedStated[channel], stated[channel], 1e-6f, "channel " + channel);
        }
    }

    private static LightingDefinition ambientLighting(float lux) {
        return LightingDefinition.tryFrom(Json.parse("""
            {
              "minecraft:lighting_settings": {
                "description": {"identifier": "minecraft:default_lighting"},
                "ambient": {"color": "#ffffff", "illuminance": %s}
              }
            }
            """.formatted(lux)).getAsJsonObject());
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
