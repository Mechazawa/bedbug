package at.ioexception.mcaddon.client.render;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bedbug's own caustics texture against the measures FINDINGS-RE sections 82 and 94 take of
 * Bedrock's: its spread, its cells, how broken its lines are, the runs of its dots, where its darkest
 * texels lie, how bright its short dashes are, its slow swell, no favoured axis, and how its frames
 * change over the loop. Every frame wraps at its edges, as the texture is read.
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

    /** The frame blurred by a Gaussian of `sigma` that wraps. */
    private static double[][] blurred(double[][] frame, int sigma) {
        int reach = 3 * sigma;
        double[] kernel = IntStream.rangeClosed(-reach, reach)
            .mapToDouble(offset -> Math.exp(-offset * offset / (2.0 * sigma * sigma))).toArray();
        double total = Arrays.stream(kernel).sum();
        double[][] across = IntStream.range(0, size).mapToObj(row -> IntStream.range(0, size)
            .mapToDouble(column -> IntStream.range(0, kernel.length)
                .mapToDouble(index -> kernel[index] * at(frame, row, column + index - reach)).sum() / total).toArray())
            .toArray(double[][]::new);
        return IntStream.range(0, size).mapToObj(row -> IntStream.range(0, size)
            .mapToDouble(column -> IntStream.range(0, kernel.length)
                .mapToDouble(index -> kernel[index] * at(across, row + index - reach, column)).sum() / total).toArray())
            .toArray(double[][]::new);
    }

    /** The texels no texel within two of them in either way is darker than: Bedrock's cell count. */
    private static long cells(double[][] frame) {
        double[][] field = blurred(frame, 2);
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

    /** Bedrock's runs of line texels along rows and columns average 1.31 texels (FINDINGS-RE 82.5). */
    @Test
    void itsLineTexelsRunAsShortAlongRowsAndColumnsAsBedrocks() {
        double[] sorted = Arrays.stream(texels()).sorted().toArray();
        double line = sorted[(int) (0.88 * (sorted.length - 1))];
        long texelsInRuns = 0;
        long runs = 0;
        for (double[][] frame : frames) {
            for (int across = 0; across < size; across++) {
                for (int along = 0; along < size; along++) {
                    // A run starts where a line texel follows one that is not, along a row and down a column.
                    if (frame[across][along] > line) texelsInRuns += 2;
                    if (frame[across][along] > line && at(frame, across, along - 1) <= line) runs++;
                    if (frame[along][across] > line && at(frame, along - 1, across) <= line) runs++;
                }
            }
        }
        double mean = texelsInRuns / (double) runs;
        assertEquals(1.31, mean, 0.06);
    }

    private static final int[][] STEPS = {{0, 1}, {1, 1}, {1, 0}, {1, -1}};

    /** The way of the local line at each texel, as an index into {@link #STEPS}. */
    private static int[][] lineSteps(double[][] frame) {
        double[][] gx = box(IntStream.range(0, size).mapToObj(row -> IntStream.range(0, size)
            .mapToDouble(column -> at(frame, row, column + 1) - at(frame, row, column - 1)).toArray())
            .toArray(double[][]::new));
        double[][] gy = box(IntStream.range(0, size).mapToObj(row -> IntStream.range(0, size)
            .mapToDouble(column -> at(frame, row + 1, column) - at(frame, row - 1, column)).toArray())
            .toArray(double[][]::new));
        double[][] xx = box(product(gx, gx));
        double[][] yy = box(product(gy, gy));
        double[][] xy = box(product(gx, gy));
        return IntStream.range(0, size).mapToObj(row -> IntStream.range(0, size).map(column -> {
            double angle = 0.5 * Math.atan2(2 * xy[row][column], xx[row][column] - yy[row][column]) + Math.PI / 2;
            double halfTurn = angle - Math.PI * Math.floor(angle / Math.PI);
            return (int) Math.floorMod(Math.round(halfTurn / (Math.PI / 4)), 4L);
        }).toArray()).toArray(int[][]::new);
    }

    private static double[][] product(double[][] first, double[][] second) {
        return IntStream.range(0, size).mapToObj(row -> IntStream.range(0, size)
            .mapToDouble(column -> first[row][column] * second[row][column]).toArray()).toArray(double[][]::new);
    }

    private static double[][] box(double[][] frame) {
        return IntStream.range(0, size).mapToObj(row -> IntStream.range(0, size)
            .mapToDouble(column -> IntStream.rangeClosed(-1, 1).mapToDouble(dy -> IntStream.rangeClosed(-1, 1)
                .mapToDouble(dx -> at(frame, row + dy, column + dx)).sum()).sum() / 9).toArray())
            .toArray(double[][]::new);
    }

    /**
     * On the ridge (the top 20 % of the field blurred 3 by 3), Bedrock's texels correlate 0.26 with the
     * next texel along the local line, and its runs of texels over its 90th percentile, stepped along
     * the line from a ridge texel whose texel one step back is not bright, are 1.575 long (FINDINGS-RE
     * 94.1): 0.127 of them three or four long and under 0.012 five or more, 37.4 runs a frame.
     */
    @Test
    void itsDotsLineUpAlongTheLinesAsBedrocksDo() {
        double[][][] boxed = Arrays.stream(frames).map(CausticsTextureTest::box).toArray(double[][][]::new);
        double[] sortedBoxed = Arrays.stream(boxed).flatMap(Arrays::stream).flatMapToDouble(Arrays::stream)
            .sorted().toArray();
        double ridge = sortedBoxed[(int) (0.8 * (sortedBoxed.length - 1))];
        double[] sorted = Arrays.stream(texels()).sorted().toArray();
        double bright = sorted[(int) (0.9 * (sorted.length - 1))];
        double sumA = 0;
        double sumB = 0;
        double sumAa = 0;
        double sumBb = 0;
        double sumAb = 0;
        long pairs = 0;
        long runLength = 0;
        long runs = 0;
        long middling = 0;
        long longRuns = 0;
        for (int index = 0; index < frames.length; index++) {
            double[][] frame = frames[index];
            int[][] steps = lineSteps(frame);
            for (int row = 0; row < size; row++) {
                for (int column = 0; column < size; column++) {
                    if (boxed[index][row][column] <= ridge) continue;
                    int[] step = STEPS[steps[row][column]];
                    double here = frame[row][column];
                    double next = at(frame, row + step[0], column + step[1]);
                    sumA += here;
                    sumB += next;
                    sumAa += here * here;
                    sumBb += next * next;
                    sumAb += here * next;
                    pairs++;
                    if (here > bright && at(frame, row - step[0], column - step[1]) <= bright) {
                        int length = 1;
                        while (length < size && at(frame, row + length * step[0], column + length * step[1]) > bright) {
                            length++;
                        }
                        runLength += length;
                        runs++;
                        if (length == 3 || length == 4) middling++;
                        if (length >= 5) longRuns++;
                    }
                }
            }
        }
        double covariance = sumAb / pairs - (sumA / pairs) * (sumB / pairs);
        double along = covariance / Math.sqrt((sumAa / pairs - Math.pow(sumA / pairs, 2))
            * (sumBb / pairs - Math.pow(sumB / pairs, 2)));
        assertEquals(0.26, along, 0.05);
        assertEquals(1.575, runLength / (double) runs, 0.05);
        assertEquals(0.127, middling / (double) runs, 0.03);
        assertTrue(longRuns / (double) runs < 0.02, "runs of five or more " + longRuns / (double) runs);
        assertEquals(37.4, runs / (double) frames.length, 3.7);
    }

    private static double pairCorrelation(int dy, int dx) {
        double sumA = 0;
        double sumB = 0;
        double sumAa = 0;
        double sumBb = 0;
        double sumAb = 0;
        long pairs = 0;
        for (double[][] frame : frames) {
            for (int row = 0; row < size; row++) {
                for (int column = 0; column < size; column++) {
                    double here = frame[row][column];
                    double next = at(frame, row + dy, column + dx);
                    sumA += here;
                    sumB += next;
                    sumAa += here * here;
                    sumBb += next * next;
                    sumAb += here * next;
                    pairs++;
                }
            }
        }
        double covariance = sumAb / pairs - (sumA / pairs) * (sumB / pairs);
        return covariance / Math.sqrt((sumAa / pairs - Math.pow(sumA / pairs, 2))
            * (sumBb / pairs - Math.pow(sumB / pairs, 2)));
    }

    /** Bedrock's texels correlate 0.266 with the next to the right and 0.289 with the next below (94.5). */
    @Test
    void itFavoursNeitherRowsNorColumns() {
        double right = pairCorrelation(0, 1);
        double down = pairCorrelation(1, 0);
        assertTrue(Math.abs(right - down) <= 0.04, "right " + right + ", down " + down);
    }

    /**
     * Bedrock's frame carries a slow swell of brightness: blurred by a Gaussian of sigma 4 a frame
     * varies by 0.148 of its mean, the frame's own mean by 0.073 over the loop, and the rings of one
     * and two cycles across the frame hold 0.041 of its power (94.3).
     */
    @Test
    void itsLightSwellsSlowlyAsBedrocksDoes() {
        double[] means = Arrays.stream(frames).mapToDouble(frame -> Arrays.stream(frame)
            .flatMapToDouble(Arrays::stream).average().orElseThrow()).toArray();
        double loopMean = Arrays.stream(means).average().orElseThrow();
        double drift = Math.sqrt(Arrays.stream(means).map(mean -> (mean - loopMean) * (mean - loopMean))
            .average().orElseThrow()) / loopMean;
        assertEquals(0.073, drift, 0.02);
        double swell = Arrays.stream(frames).mapToDouble(frame -> {
            double[] field = Arrays.stream(blurred(frame, 4)).flatMapToDouble(Arrays::stream).toArray();
            double mean = Arrays.stream(field).average().orElseThrow();
            return Math.sqrt(Arrays.stream(field).map(value -> (value - mean) * (value - mean))
                .average().orElseThrow()) / mean;
        }).average().orElseThrow();
        assertEquals(0.148, swell, 0.03);
        assertEquals(0.041, lowRingsShare(), 0.004);
    }

    /**
     * The share of the power away from the mean that lies at a whole radius of one or two cycles a
     * frame, out of all of it up to sixteen, over every frame.
     */
    private static double lowRingsShare() {
        double[] rings = new double[size / 2 + 1];
        for (double[][] frame : frames) {
            double mean = Arrays.stream(frame).flatMapToDouble(Arrays::stream).average().orElseThrow();
            double[][] real = new double[size][size];
            double[][] imaginary = new double[size][size];
            for (int row = 0; row < size; row++) {
                for (int k = 0; k < size; k++) {
                    for (int column = 0; column < size; column++) {
                        double angle = -2 * Math.PI * k * column / size;
                        real[row][k] += (frame[row][column] - mean) * Math.cos(angle);
                        imaginary[row][k] += (frame[row][column] - mean) * Math.sin(angle);
                    }
                }
            }
            for (int ky = 0; ky < size; ky++) {
                for (int kx = 0; kx < size; kx++) {
                    double sumReal = 0;
                    double sumImaginary = 0;
                    for (int row = 0; row < size; row++) {
                        double angle = -2 * Math.PI * ky * row / size;
                        sumReal += real[row][kx] * Math.cos(angle) - imaginary[row][kx] * Math.sin(angle);
                        sumImaginary += real[row][kx] * Math.sin(angle) + imaginary[row][kx] * Math.cos(angle);
                    }
                    int radius = (int) Math.rint(Math.hypot(signed(kx), signed(ky)));
                    if (radius < rings.length) rings[radius] += sumReal * sumReal + sumImaginary * sumImaginary;
                }
            }
        }
        double whole = Arrays.stream(rings, 1, rings.length).sum();
        return (rings[1] + rings[2]) / whole;
    }

    private static int signed(int frequency) {
        return frequency < size / 2 ? frequency : frequency - size;
    }

    /**
     * Bedrock's brightest values lie where lines meet: of its 8-connected pieces of texels over its
     * 90th percentile, the brightest texel of a piece of two has a median of 86 levels (94.4).
     */
    @Test
    void itsShortDashesAreNoBrighterThanBedrocks() {
        double[] sorted = Arrays.stream(texels()).sorted().toArray();
        double bright = sorted[(int) (0.9 * (sorted.length - 1))];
        List<Double> peaks = new ArrayList<>();
        for (double[][] frame : frames) {
            boolean[][] seen = new boolean[size][size];
            for (int row = 0; row < size; row++) {
                for (int column = 0; column < size; column++) {
                    if (seen[row][column] || frame[row][column] <= bright) continue;
                    seen[row][column] = true;
                    Deque<int[]> open = new ArrayDeque<>(List.of(new int[] {row, column}));
                    int members = 0;
                    double peak = 0;
                    while (!open.isEmpty()) {
                        int[] texel = open.pop();
                        members++;
                        peak = Math.max(peak, frame[texel[0]][texel[1]]);
                        for (int dy = -1; dy <= 1; dy++) {
                            for (int dx = -1; dx <= 1; dx++) {
                                int nearRow = Math.floorMod(texel[0] + dy, size);
                                int nearColumn = Math.floorMod(texel[1] + dx, size);
                                if (!seen[nearRow][nearColumn] && frame[nearRow][nearColumn] > bright) {
                                    seen[nearRow][nearColumn] = true;
                                    open.push(new int[] {nearRow, nearColumn});
                                }
                            }
                        }
                    }
                    if (members == 2) peaks.add(peak * 255);
                }
            }
        }
        double median = peaks.stream().sorted().skip(peaks.size() / 2).findFirst().orElseThrow();
        assertEquals(86, median, 9);
    }

    /**
     * Bedrock's darkest texels lie beside its lines: 0.372 of the texels two from a line (Chebyshev)
     * are nothing, against 0.142 four or more from one (94.2).
     */
    @Test
    void itsDarkestTexelsLieBesideTheLines() {
        double[] sorted = Arrays.stream(texels()).sorted().toArray();
        double line = sorted[(int) (0.88 * (sorted.length - 1))];
        long[] zeros = new long[3];
        long[] counts = new long[3];
        for (double[][] frame : frames) {
            for (int row = 0; row < size; row++) {
                for (int column = 0; column < size; column++) {
                    int distance = 4;
                    for (int dy = -3; dy <= 3; dy++) {
                        for (int dx = -3; dx <= 3; dx++) {
                            if (at(frame, row + dy, column + dx) > line) {
                                distance = Math.min(distance, Math.max(Math.abs(dy), Math.abs(dx)));
                            }
                        }
                    }
                    int band = distance == 2 ? 0 : distance == 3 ? 1 : distance == 4 ? 2 : -1;
                    if (band < 0) continue;
                    counts[band]++;
                    if (Math.round(frame[row][column] * 255) == 0) zeros[band]++;
                }
            }
        }
        double[] shares = IntStream.range(0, 3).mapToDouble(band -> zeros[band] / (double) counts[band]).toArray();
        assertEquals(0.372, shares[0], 0.05);
        assertEquals(0.283, shares[1], 0.05);
        assertEquals(0.142, shares[2], 0.05);
    }
}
