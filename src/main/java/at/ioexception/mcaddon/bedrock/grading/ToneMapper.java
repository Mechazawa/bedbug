package at.ioexception.mcaddon.bedrock.grading;

import java.util.Arrays;
import java.util.function.DoubleUnaryOperator;

/**
 * The tone mapping operators of Bedrock's `ColorPostProcessing` fragment shader, numbered as its
 * switch over `TonemapParams0.x` numbers them.
 *
 * Bedrock maps a frame of scene light into range. Java's frame is in range already, so its linear
 * light is taken as the scene light with an exposure of one, the fixed exposure of an average
 * luminance of 0.18 and a compensation of one (Bedrock's renderer file `tone_mapping.json` states a
 * constant compensation of 0), and with a white point of one, its `min_white_point` and the
 * brightest a Java frame holds. `generic` is left out: its curve reads five numbers the engine sets
 * and no file states.
 */
public enum ToneMapper {
    REINHARD("reinhard"),
    REINHARD_LUMA("reinhard_luma"),
    REINHARD_LUMINANCE("reinhard_luminance"),
    HABLE("hable"),
    ACES("aces");

    /** The exposure times the white point, squared, which every operator but `reinhard` reads. */
    static final float WHITE_SQUARED = 1f;

    private static final float[] LUMA = {0.2126f, 0.7152f, 0.0722f};

    private final String bedrockName;

    ToneMapper(String bedrockName) {
        this.bedrockName = bedrockName;
    }

    /** Null for a name with no operator here, which includes `generic`. */
    public static ToneMapper tryFrom(String name) {
        return Arrays.stream(values()).filter(mapper -> mapper.bedrockName.equals(name)).findFirst()
            .orElse(null);
    }

    /** The scene light of one pixel, linear, mapped into range. */
    public float[] map(float[] colour) {
        return switch (this) {
            case REINHARD -> each(colour, value -> value / (1 + value));
            case REINHARD_LUMA -> each(colour, value -> value * (1 + value / WHITE_SQUARED) / (1 + value));
            case REINHARD_LUMINANCE -> {
                float luminance = luminance(colour);
                float scale = luminance <= 0 ? 0
                    : luminance * (1 + luminance / WHITE_SQUARED) / (1 + luminance) / luminance;
                yield each(colour, value -> value * scale);
            }
            case HABLE -> each(colour, value -> hable(value * 2) / hable(WHITE_SQUARED));
            case ACES -> aces(colour);
        };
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
