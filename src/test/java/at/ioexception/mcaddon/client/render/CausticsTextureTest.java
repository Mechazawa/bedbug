package at.ioexception.mcaddon.client.render;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bedbug's own caustics texture against the measures FINDINGS-RE section 82.2 takes of Bedrock's:
 * its spread, its cells, how broken its lines are and how its frames change over the loop. Every
 * frame wraps at its edges, as the texture is read.
 */
class CausticsTextureTest {
    private static double[][][] frames;
    private static int size;

    @BeforeAll
    static void read() throws IOException {
        try (InputStream stream = CausticsTextureTest.class.getResourceAsStream(
            "/assets/mcaddon/textures/misc/caustics.png")) {
            BufferedImage strip = ImageIO.read(stream);
            size = strip.getWidth();
            frames = IntStream.range(0, strip.getHeight() / size)
                .mapToObj(frame -> IntStream.range(0, size)
                    .mapToObj(row -> IntStream.range(0, size)
                        .mapToDouble(column -> (strip.getRGB(column, frame * size + row) & 0xff) / 255.0).toArray())
                    .toArray(double[][]::new))
                .toArray(double[][][]::new);
        }
    }

    private static double at(double[][] frame, int row, int column) {
        return frame[Math.floorMod(row, size)][Math.floorMod(column, size)];
    }

    private static double[] texels() {
        return Arrays.stream(frames).flatMap(Arrays::stream).flatMapToDouble(Arrays::stream).toArray();
    }

    /** The frame blurred by a Gaussian of sigma 2 that wraps. */
    private static double[][] blurred(double[][] frame) {
        double[] kernel = IntStream.rangeClosed(-6, 6)
            .mapToDouble(offset -> Math.exp(-offset * offset / 8.0)).toArray();
        double total = Arrays.stream(kernel).sum();
        double[][] across = IntStream.range(0, size).mapToObj(row -> IntStream.range(0, size)
            .mapToDouble(column -> IntStream.range(0, kernel.length)
                .mapToDouble(index -> kernel[index] * at(frame, row, column + index - 6)).sum() / total).toArray())
            .toArray(double[][]::new);
        return IntStream.range(0, size).mapToObj(row -> IntStream.range(0, size)
            .mapToDouble(column -> IntStream.range(0, kernel.length)
                .mapToDouble(index -> kernel[index] * at(across, row + index - 6, column)).sum() / total).toArray())
            .toArray(double[][]::new);
    }

    /** The texels no texel within two of them in either way is darker than: Bedrock's cell count. */
    private static long cells(double[][] frame) {
        double[][] field = blurred(frame);
        return IntStream.range(0, size * size).filter(index -> {
            int row = index / size;
            int column = index % size;
            return IntStream.rangeClosed(-2, 2).allMatch(dy -> IntStream.rangeClosed(-2, 2)
                .allMatch(dx -> field[row][column] <= at(field, row + dy, column + dx)));
        }).count();
    }

    private static double correlation(double[][] first, double[][] second) {
        double[] a = Arrays.stream(first).flatMapToDouble(Arrays::stream).toArray();
        double[] b = Arrays.stream(second).flatMapToDouble(Arrays::stream).toArray();
        double meanA = Arrays.stream(a).average().orElseThrow();
        double meanB = Arrays.stream(b).average().orElseThrow();
        double product = IntStream.range(0, a.length)
            .mapToDouble(index -> (a[index] - meanA) * (b[index] - meanB)).sum();
        double squaresA = Arrays.stream(a).map(value -> (value - meanA) * (value - meanA)).sum();
        double squaresB = Arrays.stream(b).map(value -> (value - meanB) * (value - meanB)).sum();
        return product / Math.sqrt(squaresA * squaresB);
    }

    @Test
    void theTexelsSpreadAsBedrocksDo() {
        double[] texels = texels();
        double[] sorted = Arrays.stream(texels).sorted().toArray();
        assertEquals(64, frames.length);
        assertEquals(0.0706, Arrays.stream(texels).average().orElseThrow(), 0.003);
        assertEquals(0.031, sorted[sorted.length / 2], 0.004);
        double zero = Arrays.stream(texels).filter(texel -> texel == 0).count() / (double) texels.length;
        assertEquals(0.179, zero, 0.02);
        assertEquals(0.522, sorted[(int) (0.99 * sorted.length)], 0.05);
    }

    /** Bedrock's frames hold 11.3 cells each, with a spread of 1.7 between frames. */
    @Test
    void aFrameHoldsAsManyCellsAsBedrocks() {
        double cells = Arrays.stream(frames).mapToLong(CausticsTextureTest::cells).average().orElseThrow();
        assertTrue(Math.abs(cells - 11.3) < 1.7, "cells a frame " + cells);
    }

    /** Half of Bedrock's line texels, its top 12 %, have fewer than two line texels beside them. */
    @Test
    void itsLinesAreBrokenIntoDotsAsBedrocksAre() {
        double[] sorted = Arrays.stream(texels()).sorted().toArray();
        double line = sorted[(int) (0.88 * (sorted.length - 1))];
        long lines = 0;
        long ends = 0;
        for (double[][] frame : frames) {
            for (int row = 0; row < size; row++) {
                for (int column = 0; column < size; column++) {
                    if (frame[row][column] <= line) continue;
                    lines++;
                    int lineRow = row;
                    int lineColumn = column;
                    long beside = IntStream.rangeClosed(-1, 1).mapToLong(dy -> IntStream.rangeClosed(-1, 1)
                        .filter(dx -> (dy != 0 || dx != 0) && at(frame, lineRow + dy, lineColumn + dx) > line)
                        .count()).sum();
                    if (beside < 2) ends++;
                }
            }
        }
        double share = ends / (double) lines;
        assertTrue(Math.abs(share - 0.49) < 0.08, "line texels with under two line neighbours " + share);
    }

    /** Bedrock's frames half a loop apart do not correlate (-0.02), and next ones do (0.91). */
    @Test
    void itsFramesChangeOverTheLoopAsBedrocksDo() {
        double next = IntStream.range(0, frames.length)
            .mapToDouble(frame -> correlation(frames[frame], frames[(frame + 1) % frames.length]))
            .average().orElseThrow();
        double half = IntStream.range(0, frames.length)
            .mapToDouble(frame -> correlation(frames[frame], frames[(frame + 32) % frames.length]))
            .average().orElseThrow();
        assertEquals(0.91, next, 0.04);
        assertEquals(0.0, half, 0.1);
    }
}
