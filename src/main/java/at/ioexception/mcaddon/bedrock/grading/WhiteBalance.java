package at.ioexception.mcaddon.bedrock.grading;

/**
 * A grade's temperature: a white balance from the 6500 K of daylight to the Planckian white at
 * {@link #kelvin}. Bedrock blends a temperature between biomes in kelvin and builds the matrix from
 * the blend.
 *
 * @param whiteBalance the type `white_balance`, where a higher temperature warms; `color_temperature`
 *     cools
 */
public record WhiteBalance(float kelvin, boolean whiteBalance) {
    /** A temperature that is off. */
    static final float[][] IDENTITY = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};

    /**
     * The white balance as one matrix over linear sRGB, rows by columns.
     *
     * Bedrock's shader takes the colour into a cone response through a matrix folding the sRGB
     * primaries into CAT02, scales each cone by the ratio between the Planckian white at this
     * temperature and the D65 white, and comes back through the inverse. The Planckian white is
     * Krystek's rational approximation in the CIE 1960 UCS.
     *
     * The shader holds both ratios and picks one by the type, read from the Bedrock client 1.26.65.1:
     * `white_balance` is 0 and takes D65 over the temperature's white, so a higher temperature warms,
     * and `color_temperature` is 1 and takes the reverse, so a higher temperature cools.
     */
    float[][] matrix() {
        double[] daylight = cones(0.31272, 0.32903);
        double kelvinSquared = (double) kelvin * kelvin;
        double u = (0.860117757 + 1.54118254e-4 * kelvin + 1.28641212e-7 * kelvinSquared)
            / (1 + 8.42420235e-4 * kelvin + 7.08145163e-7 * kelvinSquared);
        double v = (0.317398726 + 4.22806245e-5 * kelvin + 4.20481691e-8 * kelvinSquared)
            / (1 - 2.89741816e-5 * kelvin + 1.61456053e-7 * kelvinSquared);
        double divisor = 2 * u - 8 * v + 4;
        double[] planckian = cones(3 * u / divisor, 2 * v / divisor);

        double[][] intoCones = {{0.390, 0.550, 0.009}, {0.071, 0.963, 0.001}, {0.023, 0.128, 0.936}};
        double[][] outOfCones = {{2.859, -1.629, -0.025}, {-0.210, 1.158, 0.0}, {-0.042, -0.118, 1.069}};
        float[][] matrix = new float[3][3];
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                double sum = 0;
                for (int cone = 0; cone < 3; cone++) {
                    double scale = whiteBalance ? daylight[cone] / planckian[cone] : planckian[cone] / daylight[cone];
                    sum += outOfCones[row][cone] * scale * intoCones[cone][column];
                }
                matrix[row][column] = (float) sum;
            }
        }
        return matrix;
    }

    /** CAT02's cone response to the white of unit luminance at chromaticity x, y. */
    private static double[] cones(double x, double y) {
        double[] xyz = {x / y, 1, (1 - x - y) / y};
        double[][] cat02 = {{0.7328, 0.4296, -0.1624}, {-0.7036, 1.6975, 0.0061}, {0.0030, 0.0136, 0.9834}};
        double[] response = new double[3];
        for (int row = 0; row < 3; row++) {
            response[row] = cat02[row][0] * xyz[0] + cat02[row][1] * xyz[1] + cat02[row][2] * xyz[2];
        }
        return response;
    }
}
