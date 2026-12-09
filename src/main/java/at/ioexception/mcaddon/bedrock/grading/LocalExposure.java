package at.ioexception.mcaddon.bedrock.grading;

/**
 * The surroundings Bedrock's local exposure reads round a pixel: the bilateral grid of the frame's log
 * luminance (`BuildBilateralGrid`, `FilterBilateralGrid`) mixed with its Gaussian blur
 * (`GaussianDownsample`), as `ApplyLocalExposure` mixes them.
 *
 * A frame of scene luminances is cut into cells of {@link EngineValues#LOCAL_EXPOSURE_CELL} pixels, each
 * sampled on a grid of 32 by 32, every sample split between the two of the 32 slices of log luminance
 * either side of it. Each slice is blurred across the cells by a Gaussian of radius 6 cells and sigma 3,
 * and read where a pixel stands at its own luminance, linear between cell and slice centres. The blur is
 * the log luminance at a sixteenth of the frame through a Gaussian of radius 12 texels and sigma 6.
 * `local_grid.glsl`, `local_filter.glsl`, `local_blur.glsl` and `local_exposure_apply.glsl` are the same
 * arithmetic on the frame, the samples filtered between their four nearest pixels.
 */
public final class LocalExposure {
    static final int SLICES = 32;
    private static final int SAMPLES = 32;
    private static final int FILTER_RADIUS = 6;
    private static final int BLUR_RADIUS = 12;

    private final int[] pixels;
    private final int width;
    private final int height;
    private final int cellsAcross;
    private final int cellsDown;
    /** The filtered grid: per cell and slice, the share of samples and the share of their span. */
    private final float[][] grid;

    /** @param pixels the finished frame as Java draws it, `0xRRGGBB`, row by row from the top */
    public LocalExposure(int[] pixels, int width, int height) {
        this.pixels = pixels;
        this.width = width;
        this.height = height;
        cellsAcross = Math.max(1, width / EngineValues.LOCAL_EXPOSURE_CELL);
        cellsDown = Math.max(1, height / EngineValues.LOCAL_EXPOSURE_CELL);
        grid = filtered(built());
    }

    /** The scene luminance of the surroundings of the pixel at `u`, `v` (0 to 1, from the top left). */
    public float surroundings(float u, float v) {
        float span = span(sampled(u, v));
        float blurred = blurred(u, v);
        float[] at = gridAt(u, v, span);
        double base = at[0] * 65535 < 0.5 ? logOf(blurred)
            : logOf(at[1] / at[0]) * (1 - EngineValues.LOCAL_GAUSSIAN_SHARE)
                + logOf(blurred) * EngineValues.LOCAL_GAUSSIAN_SHARE;
        return (float) Math.pow(2, base);
    }

    private float[][] built() {
        float[][] cells = new float[cellsAcross * cellsDown * SLICES][2];
        for (int cellY = 0; cellY < cellsDown; cellY++) {
            for (int cellX = 0; cellX < cellsAcross; cellX++) {
                for (int y = 0; y < SAMPLES; y++) {
                    for (int x = 0; x < SAMPLES; x++) {
                        float span = span(sampled((cellX + (x + 0.5f) / SAMPLES) / cellsAcross,
                            (cellY + (y + 0.5f) / SAMPLES) / cellsDown));
                        float deep = span * SLICES;
                        int lower = Math.clamp((int) deep, 0, SLICES - 2);
                        float upper = Math.clamp(deep - lower, 0, 1);
                        add(cells[index(cellX, cellY, lower)], 1 - upper, span);
                        add(cells[index(cellX, cellY, lower + 1)], upper, span);
                    }
                }
            }
        }
        for (float[] cell : cells) {
            cell[0] /= SAMPLES * SAMPLES;
            cell[1] /= SAMPLES * SAMPLES;
        }
        return cells;
    }

    private static void add(float[] cell, float weight, float span) {
        cell[0] += weight;
        cell[1] += weight * span;
    }

    private float[][] filtered(float[][] cells) {
        float[][] out = new float[cells.length][2];
        float spread = 0.5f * FILTER_RADIUS * FILTER_RADIUS;
        for (int cellY = 0; cellY < cellsDown; cellY++) {
            for (int cellX = 0; cellX < cellsAcross; cellX++) {
                for (int slice = 0; slice < SLICES; slice++) {
                    float[] sum = new float[2];
                    float total = 0;
                    int lastY = Math.min(cellY + FILTER_RADIUS, cellsDown - 1);
                    for (int y = Math.max(cellY - FILTER_RADIUS, 0); y <= lastY; y++) {
                        for (int x = Math.max(cellX - FILTER_RADIUS, 0);
                            x <= Math.min(cellX + FILTER_RADIUS, cellsAcross - 1); x++) {
                            float weight = (float) Math.exp(-((x - cellX) * (x - cellX) + (y - cellY) * (y - cellY))
                                / spread);
                            sum[0] += weight * cells[index(x, y, slice)][0];
                            sum[1] += weight * cells[index(x, y, slice)][1];
                            total += weight;
                        }
                    }
                    out[index(cellX, cellY, slice)] = new float[] {sum[0] / total, sum[1] / total};
                }
            }
        }
        return out;
    }

    private float[] gridAt(float u, float v, float span) {
        float atX = u * cellsAcross - 0.5f;
        float atY = v * cellsDown - 0.5f;
        float deep = span * SLICES - 0.5f;
        int cornerX = (int) Math.floor(atX);
        int cornerY = (int) Math.floor(atY);
        int slice = (int) Math.floor(deep);
        float[] value = new float[2];
        for (int z = 0; z <= 1; z++) {
            for (int y = 0; y <= 1; y++) {
                for (int x = 0; x <= 1; x++) {
                    float weight = (x == 1 ? atX - cornerX : 1 - (atX - cornerX))
                        * (y == 1 ? atY - cornerY : 1 - (atY - cornerY)) * (z == 1 ? deep - slice : 1 - (deep - slice));
                    float[] cell = grid[index(Math.clamp(cornerX + x, 0, cellsAcross - 1),
                        Math.clamp(cornerY + y, 0, cellsDown - 1), Math.clamp(slice + z, 0, SLICES - 1))];
                    value[0] += weight * cell[0];
                    value[1] += weight * cell[1];
                }
            }
        }
        return value;
    }

    /** The span of the blur at `u`, `v`, read between the blur's four nearest texels. */
    private float blurred(float u, float v) {
        int across = Math.max(1, width / EngineValues.LOCAL_EXPOSURE_BLUR_SCALE);
        int down = Math.max(1, height / EngineValues.LOCAL_EXPOSURE_BLUR_SCALE);
        float atX = u * across - 0.5f;
        float atY = v * down - 0.5f;
        int left = (int) Math.floor(atX);
        int top = (int) Math.floor(atY);
        float value = 0;
        for (int y = 0; y <= 1; y++) {
            for (int x = 0; x <= 1; x++) {
                float weight = (x == 1 ? atX - left : 1 - (atX - left)) * (y == 1 ? atY - top : 1 - (atY - top));
                value += weight * blurTexel(Math.clamp(left + x, 0, across - 1), Math.clamp(top + y, 0, down - 1),
                    across, down);
            }
        }
        return value;
    }

    private float blurTexel(int texelX, int texelY, int across, int down) {
        float spread = 0.5f * BLUR_RADIUS * BLUR_RADIUS;
        float sum = 0;
        float total = 0;
        for (int y = -BLUR_RADIUS; y <= BLUR_RADIUS; y++) {
            for (int x = -BLUR_RADIUS; x <= BLUR_RADIUS; x++) {
                float weight = (float) Math.exp(-(x * x + y * y) / spread);
                float u = Math.clamp((texelX + 0.5f + x) / across, 0, 1);
                float v = Math.clamp((texelY + 0.5f + y) / down, 0, 1);
                sum += weight * span(sampled(u, v));
                total += weight;
            }
        }
        return sum / total;
    }

    /**
     * The scene luminance at `u`, `v`: the frame's channels between its four nearest pixels, as a linear
     * sampler reads the stored frame, then decoded and taken back to scene light.
     */
    private float sampled(float u, float v) {
        float atX = u * width - 0.5f;
        float atY = v * height - 0.5f;
        int left = (int) Math.floor(atX);
        int top = (int) Math.floor(atY);
        float across = atX - left;
        float down = atY - top;
        float[] shown = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            int shift = 16 - channel * 8;
            float stored = (channel(left, top, shift) * (1 - across) + channel(left + 1, top, shift) * across)
                * (1 - down) + (channel(left, top + 1, shift) * (1 - across) + channel(left + 1, top + 1, shift)
                * across) * down;
            shown[channel] = stored <= 0.04045f ? stored / 12.92f : (float) Math.pow((stored + 0.055f) / 1.055f, 2.4);
        }
        return AutoExposure.luminance(AutoExposure.scene(shown));
    }

    private float channel(int x, int y, int shift) {
        return (pixels[Math.clamp(y, 0, height - 1) * width + Math.clamp(x, 0, width - 1)] >> shift & 0xFF) / 255f;
    }

    private int index(int cellX, int cellY, int slice) {
        return (cellY * cellsAcross + cellX) * SLICES + slice;
    }

    private static float span(float luminance) {
        double clamped = Math.clamp(luminance, Math.pow(2, EngineValues.LOCAL_LOG_LOW),
            Math.pow(2, EngineValues.LOCAL_LOG_HIGH));
        return (float) ((Math.log(clamped) / Math.log(2) - EngineValues.LOCAL_LOG_LOW)
            / (EngineValues.LOCAL_LOG_HIGH - EngineValues.LOCAL_LOG_LOW));
    }

    private static double logOf(float span) {
        return EngineValues.LOCAL_LOG_LOW + span * (EngineValues.LOCAL_LOG_HIGH - EngineValues.LOCAL_LOG_LOW);
    }
}
