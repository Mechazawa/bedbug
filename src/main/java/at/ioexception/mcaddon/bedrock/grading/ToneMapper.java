package at.ioexception.mcaddon.bedrock.grading;

import java.util.Arrays;
import java.util.function.DoubleUnaryOperator;

/**
 * The tone mapping operators of Bedrock's `ColorPostProcessing` fragment shader, numbered as its
 * switch over `TonemapParams0.x` numbers them.
 *
 * Each maps an exposed pixel of scene light into range; {@link AutoExposure} says what the scene
 * light of Java's frame is. `generic` is Lottes's 2016 curve over the brightest channel, with the
 * other channels kept in ratio to it and run toward white near the top, over the numbers in
 * {@link EngineValues}.
 */
public enum ToneMapper {
    REINHARD("reinhard"),
    REINHARD_LUMA("reinhard_luma"),
    REINHARD_LUMINANCE("reinhard_luminance"),
    HABLE("hable"),
    ACES("aces"),
    GENERIC("generic");

    private static final float[] LUMA = {0.2126f, 0.7152f, 0.0722f};

    private final String bedrockName;

    ToneMapper(String bedrockName) {
        this.bedrockName = bedrockName;
    }

    public String bedrockName() {
        return bedrockName;
    }

    /** Null for a name Bedrock has no operator by. */
    public static ToneMapper tryFrom(String name) {
        return Arrays.stream(values()).filter(mapper -> mapper.bedrockName.equals(name)).findFirst()
            .orElse(null);
    }

    /**
     * The exposed scene light of one pixel, linear, mapped into range.
     *
     * @param whiteSquared the exposure times the white point, squared, which `reinhard` and
     *     `generic` do not read
     */
    public float[] map(float[] colour, float whiteSquared) {
        return switch (this) {
            case REINHARD -> each(colour, value -> value / (1 + value));
            case REINHARD_LUMA -> each(colour, value -> value * (1 + value / whiteSquared) / (1 + value));
            case REINHARD_LUMINANCE -> {
                float luminance = luminance(colour);
                float scale = luminance <= 0 ? 0
                    : luminance * (1 + luminance / whiteSquared) / (1 + luminance) / luminance;
                yield each(colour, value -> value * scale);
            }
            case HABLE -> each(colour, value -> hable(value * 2) / hable(whiteSquared));
            case ACES -> aces(colour);
            case GENERIC -> generic(colour);
        };
    }

    private static float[] generic(float[] colour) {
        float peak = Math.max(colour[0], Math.max(colour[1], colour[2]));
        if (peak <= 0) return new float[3];

        double curved = Math.pow(peak, EngineValues.GENERIC_CONTRAST);
        double mapped = curved / (EngineValues.GENERIC_SCALE * curved + EngineValues.GENERIC_OFFSET);
        double white = Math.pow(mapped, EngineValues.GENERIC_CROSSTALK);
        return each(colour, value -> Math.pow(Math.pow(value / peak, 1 / EngineValues.GENERIC_CROSS_SATURATION)
            * (1 - white) + white, EngineValues.GENERIC_CROSS_SATURATION) * mapped);
    }

    /**
     * The exposed scene light `generic` maps to this colour, linear, the brightest channel taken at
     * most at {@link #GENERIC_TOP}.
     */
    public static float[] unmapGeneric(float[] shown) {
        float peak = Math.max(shown[0], Math.max(shown[1], shown[2]));
        if (peak <= 0) return new float[3];
        if (peak > 1) return each(shown, value -> value / PAST_TOP * topExposed());

        double top = Math.min(peak, GENERIC_TOP);
        double white = Math.pow(top, EngineValues.GENERIC_CROSSTALK);
        double curved = EngineValues.GENERIC_OFFSET * top / (1 - EngineValues.GENERIC_SCALE * top);
        double exposed = Math.pow(curved, 1 / EngineValues.GENERIC_CONTRAST);
        return each(shown, value -> {
            double mixed = Math.pow(value / peak, 1 / EngineValues.GENERIC_CROSS_SATURATION);
            double ratio = Math.clamp((mixed - white) / Math.max(1 - white, 1e-6), 0, 1);
            return Math.pow(ratio, EngineValues.GENERIC_CROSS_SATURATION) * exposed;
        });
    }

    /**
     * Per channel, the share of what `generic` shows of the scene light {@link #unmapGeneric} reads
     * this colour as that the colour itself holds. It is one wherever `generic` can show the colour,
     * and for a value above one, which is scene light already.
     * Near the curve's top `generic` runs every channel toward the brightest, so a bright saturated
     * colour, such as Java's noon sky, reads as a paler one and its other channels as lower.
     */
    public static float[] beyondGeneric(float[] shown) {
        if (Math.max(shown[0], Math.max(shown[1], shown[2])) > 1) return new float[] {1, 1, 1};
        float[] back = GENERIC.map(unmapGeneric(shown), 0);
        return new float[] {share(shown[0], back[0]), share(shown[1], back[1]), share(shown[2], back[2])};
    }

    private static float share(float shown, float back) {
        return back > 0 ? shown / back : 1;
    }

    /**
     * The brightest a pixel of Java's frame is read as by {@link #unmapGeneric}, linear. Java draws its
     * noon sky, `#79a6ff`, at full blue, where `generic` is so flat that the sky would read as scene
     * light far past anything Bedrock's exposure shows, and a grade lifting it a little would run it
     * to white. Read at most this bright, that sky is a scene luminance of 23, the luminance of
     * Mojang's own noon sky (a log average of 24). {@link #beyondGeneric} gives a brighter pixel its
     * own colour back.
     */
    public static final float GENERIC_TOP = 0.8f;

    /**
     * The frame value Bedbug Vibrant hands the top itself on as, when it hands on light past the top:
     * light past the top is that many times this value over {@link #PAST_TOP}. A value of exactly one is
     * Java's own white, which {@link #beyondGeneric} draws a quarter brighter in linear light than the
     * top, and the pack's sixteen bit target rounds a value within about a two thousandth of one to
     * exactly one. Handed on as one, the light just past the top came back as Java's white, a ring one
     * pixel wide round every place where the pack's light crosses the top, such as the air round a high
     * sun. Handed on as this, it stays above one.
     */
    public static final float PAST_TOP = 1.01f;

    /**
     * The exposed scene light white at {@link #GENERIC_TOP} is read as. A frame value above one, which
     * Java's own frame never holds and Bedbug Vibrant writes for light past that top, such as the sun's
     * disc and its glints on water, is read as that many times this light over {@link #PAST_TOP}, colour
     * and all.
     */
    public static double topExposed() {
        double curved = EngineValues.GENERIC_OFFSET * GENERIC_TOP / (1 - EngineValues.GENERIC_SCALE * GENERIC_TOP);
        return Math.pow(curved, 1 / EngineValues.GENERIC_CONTRAST);
    }

    private static double hable(double value) {
        return (value * (value * 0.15f + 0.05f) + 0.004f) / (value * (value * 0.15f + 0.5f) + 0.06f)
            - 0.06666666;
    }

    /** Stephen Hill's fit of the ACES reference transform and output transform, as Bedrock runs it. */
    private static float[] aces(float[] colour) {
        float[] input = multiply(new float[][] {{0.59719f, 0.35458f, 0.04823f},
            {0.07600f, 0.90834f, 0.01566f}, {0.02840f, 0.13383f, 0.83777f}}, colour);
        float[] fitted = each(input, value -> (value * (value + 0.0245786f) - 0.000090537f)
            / (value * (value * 0.983729f + 0.4329510f) + 0.238081f));
        return each(multiply(new float[][] {{1.60475f, -0.53108f, -0.07367f},
            {-0.10208f, 1.10813f, -0.00605f}, {-0.00327f, -0.07276f, 1.07602f}}, fitted),
            value -> Math.clamp(value, 0, 1));
    }

    private static float[] multiply(float[][] matrix, float[] colour) {
        float[] result = new float[3];
        for (int row = 0; row < 3; row++) {
            result[row] = matrix[row][0] * colour[0] + matrix[row][1] * colour[1] + matrix[row][2] * colour[2];
        }
        return result;
    }

    private static float luminance(float[] colour) {
        return colour[0] * LUMA[0] + colour[1] * LUMA[1] + colour[2] * LUMA[2];
    }

    private static float[] each(float[] colour, DoubleUnaryOperator channel) {
        return new float[] {(float) channel.applyAsDouble(colour[0]),
            (float) channel.applyAsDouble(colour[1]), (float) channel.applyAsDouble(colour[2])};
    }
}
