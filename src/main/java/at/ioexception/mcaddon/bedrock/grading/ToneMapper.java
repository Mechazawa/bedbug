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
     * The exposed scene light `generic` maps to this colour, linear. A channel at or past the
     * brightest the curve reaches is taken just under it.
     */
    public static float[] unmapGeneric(float[] shown) {
        float peak = Math.max(shown[0], Math.max(shown[1], shown[2]));
        if (peak <= 0) return new float[3];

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
     * The brightest output {@link #unmapGeneric} inverts: one step of an eight bit channel under the
     * curve's own top, past which the curve is too flat to invert.
     */
    static final float GENERIC_TOP = Math.min(1f, 1f / EngineValues.GENERIC_SCALE) - 1f / 512;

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
