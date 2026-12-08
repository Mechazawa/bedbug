package at.ioexception.mcaddon.bedrock.grading;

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
    /** The average a grade with no tone mapper does not read. */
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
        float[] cooled = temperature(11000, "color_temperature").uniforms().grade(0.5f, 0.5f, 0.5f, UNUSED);
        float[] warmed = temperature(11000, "white_balance").uniforms().grade(0.5f, 0.5f, 0.5f, UNUSED);

        assertTrue(cooled[2] > cooled[0] * 1.2f, "11000 K colour temperature makes a grey " + Arrays.toString(cooled));
        assertTrue(warmed[0] > warmed[2] * 1.2f, "11000 K white balance makes a grey " + Arrays.toString(warmed));
    }

    private static ColourGrade temperature(int kelvin, String type) {
        return ColourGrade.tryFrom((JsonObject) Json.parse("""
            {"color_grading": {"temperature": {"enabled": true, "temperature": %d, "type": "%s"}}}
            """.formatted(kelvin, type)));
    }

    @Test
    void eachPixelTakesTheBandItsLuminanceFallsIn() {
        GradeUniforms uniforms = grade().uniforms();

        assertArrayEquals(new float[] {0.13741f, 0.17056f, 0.24878f},
            uniforms.grade(0.1f, 0.2f, 0.3f, UNUSED), TOLERANCE);
        assertArrayEquals(new float[] {0.56715f, 0.36478f, 0.27562f},
            uniforms.grade(0.5f, 0.4f, 0.3f, UNUSED), TOLERANCE);
        assertArrayEquals(new float[] {1.00000f, 0.79871f, 0.37936f},
            uniforms.grade(0.9f, 0.85f, 0.8f, UNUSED), TOLERANCE);
    }

    @Test
    void aFileStatingNothingLeavesTheFrameAlone() {
        GradeUniforms nothing = ColourGrade.tryFrom((JsonObject) Json.parse("{}")).uniforms();

        assertTrue(nothing.leavesFrameAlone());
        assertArrayEquals(new float[] {0.3f, 0.6f, 0.9f}, nothing.grade(0.3f, 0.6f, 0.9f, UNUSED), TOLERANCE);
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
     * pixel come up, and `hable` against the white of Java's brightest pixel.
     */
    @Test
    void aNamedToneMapperMapsTheExposedSceneLight() {
        assertArrayEquals(new float[] {0.2f, 0.5f, 0.9f}, mapped("generic").uniforms().grade(0.2f, 0.5f, 0.9f,
            AutoExposure.MAX_AVERAGE), TOLERANCE);
        assertArrayEquals(new float[] {0.40915f, 0.75140f, 0.90808f},
            mapped("reinhard").uniforms().grade(0.2f, 0.5f, 0.9f, AutoExposure.MAX_AVERAGE), TOLERANCE);
        assertArrayEquals(new float[] {0.18173f, 0.43388f, 0.18173f}, mapped("hable").uniforms().grade(0.2f, 0.5f, 0.2f,
            AutoExposure.MAX_AVERAGE), TOLERANCE);
        assertEquals(-1f, grade().uniforms().value(GradeUniforms.TONE_MAPPER, 0));
    }

    /** A frame whose average is an eighth of the top clamp is exposed three stops up. */
    @Test
    void aDarkerFrameIsExposedUp() {
        assertArrayEquals(new float[] {0.71440f, 0.79113f, 0.98652f},
            mapped("generic").uniforms().grade(0.2f, 0.5f, 0.9f, AutoExposure.MAX_AVERAGE / 8), TOLERANCE);
    }

    /**
     * A pixel whose scene light is the frame's average comes out as `generic` shows the middle grey,
     * 0.139028, which is sRGB 0.408672.
     */
    @Test
    void thePixelAtTheAverageShowsAsTheMiddleGrey() {
        float average = 2;
        float shown = encode(ToneMapper.GENERIC.map(
            new float[] {average * AutoExposure.REFERENCE, average * AutoExposure.REFERENCE,
                average * AutoExposure.REFERENCE}, 1)[0]);

        assertArrayEquals(new float[] {0.408672f, 0.408672f, 0.408672f},
            mapped("generic").uniforms().grade(shown, shown, shown, average), TOLERANCE);
    }

    /** A collection naming no operator takes the whole world collection's, and one naming its own keeps it. */
    @Test
    void aGradeNamingNoOperatorTakesTheWholeWorldOne() {
        assertEquals(ToneMapper.HABLE.ordinal(), grade().uniforms("hable").value(GradeUniforms.TONE_MAPPER, 0));
        assertEquals(ToneMapper.REINHARD.ordinal(),
            mapped("reinhard").uniforms("hable").value(GradeUniforms.TONE_MAPPER, 0));
    }

    private static float encode(float linear) {
        return linear <= 0.0031308f ? linear * 12.92f : 1.055f * (float) Math.pow(linear, 1 / 2.4) - 0.055f;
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
