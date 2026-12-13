package at.ioexception.mcaddon.bedrock.grading;

import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A grade against numbers worked out by hand from Bedrock's `ColorPostProcessing` shader.
 *
 * The expected values come from a separate transcription of that shader's arithmetic with its tone
 * mapper off and the average luminance at 0.18: decode sRGB, take the luminance, apply the white
 * balance, then contrast about 0.18, saturation about the luminance, gain, offset scaled by 0.18 and
 * the gamma against 2.2, each picked from the shadows, the midtones or the highlights by the
 * pixel's luminance. The three pixels fall in the shadows' blend toward the midtones, in the
 * highlights' blend and past the highlights' edge.
 */
class ColourGradeTest {
    private static final float TOLERANCE = 2e-4f;
    /** The average and surroundings a grade with no tone mapper does not read. */
    private static final float UNUSED = 0;

    private static final String GRADE = """
        {
          "description": {"identifier": "tp:test"},
          "color_grading": {
            "midtones": {
              "contrast": [1.3, 1.1, 0.9],
              "saturation": [0.6, 0.6, 0.6],
              "gain": [1.1, 0.9, 1.0],
              "offset": [0.02, 0.0, -0.01],
              "gamma": [2.4, 2.2, 2.0]
            },
            "shadows": {"enabled": true, "shadowsMax": 0.5, "gain": [0.8, 0.8, 1.2]},
            "highlights": {"enabled": true, "highlightsMin": 2.0, "saturation": [1.5, 1.5, 1.5]},
            "temperature": {"enabled": true, "temperature": 4000, "type": "color_temperature"}
          }
        }
        """;

    private static ColourGrade grade() {
        return ColourGrade.tryFrom((JsonObject) Json.parse(GRADE));
    }

    @Test
    void aColourTemperatureBelowDaylightWarmsTheFrame() {
        float[][] matrix = grade().temperatureMatrix();

        assertArrayEquals(new float[] {1.14000f, 0.26133f, 0.01330f}, matrix[0], TOLERANCE);
        assertArrayEquals(new float[] {-0.01322f, 0.93742f, -0.00101f}, matrix[1], TOLERANCE);
        assertArrayEquals(new float[] {-0.01167f, -0.05269f, 0.59874f}, matrix[2], TOLERANCE);
    }

    /**
     * Mojang's ice spikes grade, 11000 K under `color_temperature`, turns a grey bluer and the same
     * temperature under `white_balance` turns it redder, as Mojang's 1.21.90 notes describe the two
     * types.
     */
    @Test
    void aColourTemperatureAboveDaylightCoolsTheFrame() {
        float[] cooled = temperature(11000, "color_temperature").uniforms().grade(0.5f, 0.5f, 0.5f, UNUSED, UNUSED);
        float[] warmed = temperature(11000, "white_balance").uniforms().grade(0.5f, 0.5f, 0.5f, UNUSED, UNUSED);

        assertTrue(cooled[2] > cooled[0] * 1.2f, "11000 K colour temperature makes a grey " + Arrays.toString(cooled));
        assertTrue(warmed[0] > warmed[2] * 1.2f, "11000 K white balance makes a grey " + Arrays.toString(warmed));
    }

    /**
     * White through the white balance, worked out from the shader's own float literals: Krystek's
     * Planckian locus, CAT02 and its `LIN_2_LMS` and `LMS_2_LIN` matrices. The Planckian white at
     * 6500 K is not D65 and the two three-digit matrices are not each other's inverse, so 6500 K
     * tints white under both types.
     */
    @Test
    void whiteTakesTheShadersTintAtEachTemperature() {
        assertWhite(4000, "white_balance", 0.61077f, 1.07499f, 1.77699f);
        assertWhite(4000, "color_temperature", 1.41462f, 0.92319f, 0.53437f);
        assertWhite(6500, "white_balance", 0.95582f, 1.01616f, 0.96504f);
        assertWhite(6500, "color_temperature", 1.04410f, 0.98250f, 1.03598f);
        assertWhite(11000, "white_balance", 1.16189f, 1.00357f, 0.64687f);
        assertWhite(11000, "color_temperature", 0.84525f, 0.99435f, 1.50253f);
    }

    private static void assertWhite(int kelvin, String type, float... expected) {
        float[][] matrix = temperature(kelvin, type).temperatureMatrix();
        float[] white = new float[3];
        for (int row = 0; row < 3; row++) {
            white[row] = matrix[row][0] + matrix[row][1] + matrix[row][2];
        }
        assertArrayEquals(expected, white, TOLERANCE, kelvin + " K " + type + " makes white " + Arrays.toString(white));
    }

    private static ColourGrade temperature(int kelvin, String type) {
        return ColourGrade.tryFrom((JsonObject) Json.parse("""
            {"color_grading": {"temperature": {"enabled": true, "temperature": %d, "type": "%s"}}}
            """.formatted(kelvin, type)));
    }

    @Test
    void twoGradesBlendTheirTemperaturesInKelvin() {
        GradeUniforms.Blend blend = new GradeUniforms.Blend();
        blend.add(temperature(9000, "color_temperature").uniforms(), 0.2432f);
        blend.add(temperature(6500, "color_temperature").uniforms(), 0.7568f);
        GradeUniforms blended = blend.result();

        float[][] expected = new WhiteBalance(0.2432f * 9000 + 0.7568f * 6500, false).matrix();
        for (int column = 0; column < 3; column++) {
            for (int row = 0; row < 3; row++) {
                assertEquals(expected[row][column], blended.value(GradeUniforms.TEMPERATURE + column, row), 1e-5f);
            }
        }
    }

    @Test
    void aGradeWithItsTemperatureOffBlendsTowardNoWhiteBalance() {
        GradeUniforms.Blend blend = new GradeUniforms.Blend();
        blend.add(temperature(9000, "color_temperature").uniforms(), 0.25f);
        blend.add(ColourGrade.NONE.uniforms(), 0.75f);
        GradeUniforms blended = blend.result();

        float[][] warm = new WhiteBalance(9000, false).matrix();
        assertEquals(0.25f * warm[0][0] + 0.75f, blended.value(GradeUniforms.TEMPERATURE, 0), 1e-5f);
        assertEquals(0.25f * warm[1][0], blended.value(GradeUniforms.TEMPERATURE, 1), 1e-5f);
    }

    @Test
    void eachPixelTakesTheBandItsLuminanceFallsIn() {
        GradeUniforms uniforms = grade().uniforms();

        assertArrayEquals(new float[] {0.13741f, 0.17056f, 0.24878f},
            uniforms.grade(0.1f, 0.2f, 0.3f, UNUSED, UNUSED), TOLERANCE);
        assertArrayEquals(new float[] {0.56715f, 0.36478f, 0.27562f},
            uniforms.grade(0.5f, 0.4f, 0.3f, UNUSED, UNUSED), TOLERANCE);
        assertArrayEquals(new float[] {1.00000f, 0.79871f, 0.37936f},
            uniforms.grade(0.9f, 0.85f, 0.8f, UNUSED, UNUSED), TOLERANCE);
    }

    @Test
    void aFileStatingNothingLeavesTheFrameAlone() {
        GradeUniforms nothing = ColourGrade.tryFrom((JsonObject) Json.parse("{}")).uniforms();

        assertTrue(nothing.leavesFrameAlone());
        assertArrayEquals(new float[] {0.3f, 0.6f, 0.9f}, nothing.grade(0.3f, 0.6f, 0.9f, UNUSED, UNUSED), TOLERANCE);
        assertFalse(grade().uniforms().leavesFrameAlone());
    }

    @Test
    void halfWayBetweenTwoBiomesIsHalfOfEachGrade() {
        GradeUniforms.Blend blend = new GradeUniforms.Blend();
        blend.add(grade().uniforms(), 1);
        blend.add(GradeUniforms.NONE, 1);
        GradeUniforms halfway = blend.result();

        assertEquals(1.15f, halfway.value(GradeUniforms.CONTRAST + 1, 0), TOLERANCE);
        assertEquals(0.8f, halfway.value(GradeUniforms.SATURATION + 1, 2), TOLERANCE);
        assertEquals(0.5f, halfway.value(GradeUniforms.GAIN, 3), TOLERANCE);
    }

    /**
     * At the exposure of a daylight frame `generic` gives Java's pixel back, and the other operators
     * map the scene light it stands for: `reinhard` per channel, so the darker channels of a bright
     * pixel come up, and `hable` against the white point of `f_stop` 19. A tone mapped frame leaves
     * with the plain 2.2 power Bedrock's post chain hands the screen, so Java's sRGB pixel 0.2 comes back
     * at 0.21243.
     */
    @Test
    void aNamedToneMapperMapsTheExposedSceneLight() {
        assertArrayEquals(new float[] {0.21243f, 0.49623f, 0.89706f},
            mapped("generic").uniforms().grade(0.2f, 0.5f, 0.9f,
            AutoExposure.MAX_AVERAGE, AutoExposure.MAX_AVERAGE), TOLERANCE);
        assertArrayEquals(new float[] {0.45009f, 0.77818f, 0.92067f},
            mapped("reinhard").uniforms().grade(0.2f, 0.5f, 0.9f, AutoExposure.MAX_AVERAGE,
                AutoExposure.MAX_AVERAGE), TOLERANCE);
        assertArrayEquals(new float[] {0.21452f, 0.46676f, 0.21452f}, mapped("hable").uniforms().grade(0.2f, 0.5f, 0.2f,
            AutoExposure.MAX_AVERAGE, AutoExposure.MAX_AVERAGE), TOLERANCE);
        assertEquals(-1f, grade().uniforms().value(GradeUniforms.TONE_MAPPER, 0));
    }

    /** A frame whose average is an eighth of the top clamp is exposed three stops up. */
    @Test
    void aDarkerFrameIsExposedUp() {
        assertArrayEquals(new float[] {0.48695f, 0.72522f, 0.98607f},
            mapped("generic").uniforms().grade(0.2f, 0.5f, 0.9f, AutoExposure.MAX_AVERAGE / 8,
                AutoExposure.MAX_AVERAGE / 8), TOLERANCE);
    }

    /**
     * A pixel whose scene light is the frame's average comes out as `generic` shows the middle grey,
     * 0.116355, which the plain 2.2 power hands on as 0.376146.
     */
    /**
     * A dark pixel in surroundings as dark as itself, in a frame whose average is bright, keeps a
     * quarter of its distance below the average less: Bedrock's local exposure keeps 0.75 of the
     * surroundings' distance and all of the pixel's own. `generic` is near a straight line that far
     * down, so the shown light rises by about that much.
     */
    @Test
    void darkSurroundingsAreLiftedAQuarterOfTheirStopsTowardTheAverage() {
        float shown = 0.1f;
        float own = AutoExposure.luminance(AutoExposure.scene(new float[] {Srgb.decode(shown), Srgb.decode(shown),
            Srgb.decode(shown)}));
        GradeUniforms generic = mapped("generic").uniforms();
        float apart = generic.grade(shown, shown, shown, AutoExposure.MAX_AVERAGE, AutoExposure.MAX_AVERAGE)[0];
        float alone = generic.grade(shown, shown, shown, AutoExposure.MAX_AVERAGE, own)[0];

        double lift = Math.pow(2, 0.25 * Math.log(AutoExposure.MAX_AVERAGE / own) / Math.log(2));
        assertEquals(lift, Math.pow(alone, 2.2) / Math.pow(apart, 2.2), lift * 0.03);
    }

    /**
     * Java's noon sky, sRGB (121, 166, 255), is brighter and more saturated than anything `generic`
     * shows, since near its top the curve runs every channel toward the brightest. A tone mapped grade
     * that changes nothing else leaves its linear light as Java drew it, handed on with the plain 2.2
     * power.
     */
    @Test
    void aGradeChangingNothingLeavesJavasNoonSkyAlone() {
        float[] sky = {121 / 255f, 166 / 255f, 1};
        float own = AutoExposure.luminance(AutoExposure.scene(new float[] {Srgb.decode(sky[0]), Srgb.decode(sky[1]),
            Srgb.decode(sky[2])}));

        float[] handedOn = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            handedOn[channel] = (float) Math.pow(Srgb.decode(sky[channel]), 1 / 2.2);
        }
        assertArrayEquals(handedOn, mapped("generic").uniforms().grade(sky[0], sky[1], sky[2], own, own), 0.5f / 255);
    }


    @Test
    void thePixelAtTheAverageShowsAsTheMiddleGrey() {
        float average = 0.25f;
        float shown = Srgb.encode(ToneMapper.GENERIC.map(
            new float[] {average * AutoExposure.REFERENCE, average * AutoExposure.REFERENCE,
                average * AutoExposure.REFERENCE}, 1)[0]);

        assertArrayEquals(new float[] {0.376146f, 0.376146f, 0.376146f},
            mapped("generic").uniforms().grade(shown, shown, shown, average, average), TOLERANCE);
    }

    /** A collection naming no operator takes the whole world collection's, and one naming its own keeps it. */
    @Test
    void aGradeNamingNoOperatorTakesTheWholeWorldOne() {
        assertEquals(ToneMapper.HABLE.ordinal(), grade().uniforms("hable").value(GradeUniforms.TONE_MAPPER, 0));
        assertEquals(ToneMapper.REINHARD.ordinal(),
            mapped("reinhard").uniforms("hable").value(GradeUniforms.TONE_MAPPER, 0));
    }


    private static ColourGrade mapped(String operator) {
        return ColourGrade.tryFrom((JsonObject) Json.parse("{\"tone_mapping\": {\"operator\": \"" + operator
            + "\"}}"));
    }

    @Test
    void aBlendTakesTheToneMapperWeighingMost() {
        GradeUniforms hable = ColourGrade.tryFrom(
            (JsonObject) Json.parse("{\"tone_mapping\": {\"operator\": \"hable\"}}")).uniforms();
        GradeUniforms.Blend blend = new GradeUniforms.Blend();
        blend.add(hable, 2);
        blend.add(GradeUniforms.NONE, 1);

        assertEquals(ToneMapper.HABLE.ordinal(), blend.result().value(GradeUniforms.TONE_MAPPER, 0));
    }
}
