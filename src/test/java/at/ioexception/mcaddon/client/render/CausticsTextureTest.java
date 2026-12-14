package at.ioexception.mcaddon.client.render;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.function.ToDoubleFunction;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bedbug's own caustics texture against Bedrock's: the spread of its texels (FINDINGS-RE 19.4) and the
 * size and shape of its cells, measured on the floor of Bedrock's picture of pair 06n laid flat at 16
 * texels a block, the density a 32 texel frame has at Bedrock's scale of 0.5.
 */
class CausticsTextureTest {
    private static final int TEXELS_A_BLOCK = 16;
    /** The window measured: as large as the floor 06n shows near the camera, 8.5 by 3.9 blocks. */
    private static final int ACROSS = 136;
    private static final int DOWN = 62;

    private static double[][][] frames;

    @BeforeAll
    static void read() throws IOException {
        try (InputStream stream = CausticsTextureTest.class.getResourceAsStream(
            "/assets/mcaddon/textures/misc/caustics.png")) {
            BufferedImage strip = ImageIO.read(stream);
            int size = strip.getWidth();
            frames = IntStream.range(0, strip.getHeight() / size)
                .mapToObj(frame -> IntStream.range(0, size)
                    .mapToObj(row -> IntStream.range(0, size)
                        .mapToDouble(column -> (strip.getRGB(column, frame * size + row) & 0xff) / 255.0).toArray())
                    .toArray(double[][]::new))
                .toArray(double[][][]::new);
        }
    }

    /** A frame repeated over the measured window. */
    private static double[][] tiled(double[][] frame) {
        return IntStream.range(0, DOWN).mapToObj(row -> IntStream.range(0, ACROSS)
            .mapToDouble(column -> frame[row % frame.length][column % frame.length]).toArray())
            .toArray(double[][]::new);
    }

    private static double percentile(double[][] window, double share) {
        double[] sorted = Arrays.stream(window).flatMapToDouble(Arrays::stream).sorted().toArray();
        return sorted[(int) Math.floor(share * (sorted.length - 1))];
    }

    /** The bright runs that start in a block along a row or a column, the mean of the two ways. */
    private static double runsPerBlock(double[][] window, double share) {
        double threshold = percentile(window, share);
        long across = IntStream.range(0, DOWN).mapToLong(row -> IntStream.range(1, ACROSS)
            .filter(column -> window[row][column] > threshold && window[row][column - 1] <= threshold).count()).sum();
        long down = IntStream.range(1, DOWN).mapToLong(row -> IntStream.range(0, ACROSS)
            .filter(column -> window[row][column] > threshold && window[row - 1][column] <= threshold).count()).sum();
        double blocks = DOWN * ACROSS / (double) TEXELS_A_BLOCK;
        return (across + down) / 2.0 / blocks;
    }

    /** The pieces the bright texels form, joined by their sides, per square block. */
    private static double piecesPerSquareBlock(double[][] window, double share) {
        double threshold = percentile(window, share);
        boolean[][] seen = new boolean[DOWN][ACROSS];
        int pieces = 0;
        for (int row = 0; row < DOWN; row++) {
            for (int column = 0; column < ACROSS; column++) {
                if (seen[row][column] || window[row][column] <= threshold) continue;
                pieces++;
                ArrayDeque<int[]> open = new ArrayDeque<>();
                open.add(new int[] {row, column});
                seen[row][column] = true;
                while (!open.isEmpty()) {
                    int[] at = open.poll();
                    for (int[] step : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        int nextRow = at[0] + step[0];
                        int nextColumn = at[1] + step[1];
                        if (nextRow < 0 || nextRow >= DOWN || nextColumn < 0 || nextColumn >= ACROSS) continue;
                        if (seen[nextRow][nextColumn] || window[nextRow][nextColumn] <= threshold) continue;
                        seen[nextRow][nextColumn] = true;
                        open.add(new int[] {nextRow, nextColumn});
                    }
                }
            }
        }
        return pieces / (DOWN * ACROSS / (double) (TEXELS_A_BLOCK * TEXELS_A_BLOCK));
    }

    private static double meanOverFrames(ToDoubleFunction<double[][]> measure) {
        return IntStream.range(0, frames.length).filter(frame -> frame % 8 == 0)
            .mapToObj(frame -> tiled(frames[frame])).mapToDouble(measure).average().orElseThrow();
    }

    @Test
    void theTexelsSpreadAsBedrocksDo() {
        double[] texels = Arrays.stream(frames).flatMap(Arrays::stream).flatMapToDouble(Arrays::stream).sorted()
            .toArray();
        assertEquals(64, frames.length);
        assertEquals(0.0706, Arrays.stream(texels).average().orElseThrow(), 0.002);
        assertEquals(0.031, texels[texels.length / 2], 0.004);
        assertEquals(0.088, Arrays.stream(texels).filter(texel -> texel > 0.2).count() / (double) texels.length,
            0.015);
    }

    /**
     * Bedrock's floor in 06n starts 2.0 runs a block over its 70th percentile and 1.3 over its 85th,
     * in 6.5 and 9.4 pieces a square block. Laid on the floor in perspective a texture loses about a
     * tenth of its runs and a twentieth of its pieces, so the texture holds a little more of both.
     * Cells a block across, joined into one net, start 1.8 runs and 3 pieces over the 70th.
     */
    @Test
    void itsCellsAreAsSmallAndAsBrokenAsBedrocks() {
        double runs = meanOverFrames(window -> runsPerBlock(window, 0.70));
        double pieces = meanOverFrames(window -> piecesPerSquareBlock(window, 0.70));
        double brightPieces = meanOverFrames(window -> piecesPerSquareBlock(window, 0.85));

        assertTrue(runs > 1.95 && runs < 2.4, "runs a block " + runs);
        assertTrue(pieces > 5.5 && pieces < 8.5, "pieces a square block " + pieces);
        assertTrue(brightPieces > 8.5 && brightPieces < 12, "bright pieces a square block " + brightPieces);
    }
}
