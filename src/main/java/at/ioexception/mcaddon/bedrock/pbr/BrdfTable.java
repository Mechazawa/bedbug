package at.ioexception.mcaddon.bedrock.pbr;

import java.util.stream.IntStream;

/**
 * The split sum's table: the share `A` of the reflectance and the bias `B` a surface reflects of the
 * ambient specular, `F0 A + B`, by how squarely it faces the eye and its roughness.
 *
 * Bedrock reads a table of 256 by 256 texels of eight bits, whose rule is its `GenerateBrdf` shader at
 * 512 samples, read from the Bedrock client 1.26.65.1: a texel's column is `N.V` and its row the linear
 * roughness `r`, the top row at `r` of one; GGX at `a = r^2` sampled at the Hammersley points with the
 * azimuth `2 pi i / N`, the view `(sqrt(1 - N.V^2), 0, N.V)`, and for each sample with `N.L` above
 * nothing `G1(N.V) G1(N.L) V.H / (N.H N.V)` with `G1(x) = x / (x (1 - k) + k + 0.0001)` and
 * `k = a / 2`, split by Schlick's `(1 - V.H)^5`. A reader looks it up at `(N.V, 1 - r)`, filtered
 * between the four nearest texels. This class makes the same table, which the shader pack reads as
 * `brdfTable`.
 */
public final class BrdfTable {
    public static final int SIZE = 256;
    public static final int SAMPLES = 512;

    /** The sine of each sample's azimuth, which the sideways part of its half vector is. */
    private static final double[] SINES = IntStream.range(0, SAMPLES)
        .mapToDouble(index -> Math.sin(2 * Math.PI * index / SAMPLES)).toArray();
    private static final byte[] TEXELS = build();

    private BrdfTable() {
    }

    /** The texels as RGBA bytes, row by row from the top: `A` in red, `B` in green. */
    public static byte[] texels() {
        return TEXELS.clone();
    }

    /** `A` and `B` read the way the shader pack reads them, between the four nearest texels. */
    public static float[] at(float facingView, float roughness) {
        float across = Math.clamp(facingView * SIZE - 0.5f, 0, SIZE - 1);
        float down = Math.clamp((1 - roughness) * SIZE - 0.5f, 0, SIZE - 1);
        int left = (int) across;
        int top = (int) down;
        int right = Math.min(left + 1, SIZE - 1);
        int bottom = Math.min(top + 1, SIZE - 1);
        float sideways = across - left;
        float downward = down - top;
        float[] read = new float[2];
        for (int channel = 0; channel < 2; channel++) {
            float upper = lerp(texel(left, top, channel), texel(right, top, channel), sideways);
            float lower = lerp(texel(left, bottom, channel), texel(right, bottom, channel), sideways);
            read[channel] = lerp(upper, lower, downward);
        }
        return read;
    }

    /** `A` and `B` by the rule itself at this facing and roughness, at {@link #SAMPLES} samples. */
    public static double[] integrate(double facingView, double roughness) {
        return integrate(facingView, roughness * roughness / 2, halfways(roughness * roughness));
    }

    /** The sideways part and the height of each sample's half vector at this alpha, in turn. */
    private static double[] halfways(double alpha) {
        double[] halfways = new double[SAMPLES * 2];
        for (int index = 0; index < SAMPLES; index++) {
            double xi = Integer.toUnsignedLong(Integer.reverse(index)) * 2.3283064365386963e-10;
            double cosTheta = Math.sqrt((1 - xi) / (xi * (alpha * alpha - 1) + 1));
            halfways[index * 2] = SINES[index] * Math.sqrt(1 - cosTheta * cosTheta);
            halfways[index * 2 + 1] = cosTheta;
        }
        return halfways;
    }

    private static double[] integrate(double facingView, double k, double[] halfways) {
        double viewX = Math.sqrt(1 - facingView * facingView);
        double viewShadowing = shadowing(facingView, k);
        double scale = 0;
        double bias = 0;
        for (int index = 0; index < SAMPLES; index++) {
            double cosTheta = halfways[index * 2 + 1];
            double viewHalf = viewX * halfways[index * 2] + facingView * cosTheta;
            double facingLight = 2 * viewHalf * cosTheta - facingView;
            if (facingLight <= 0) continue;
            double visible = viewShadowing * shadowing(facingLight, k) * viewHalf / (cosTheta * facingView);
            double away = 1 - viewHalf;
            double fresnel = away * away * away * away * away;
            scale += visible * (1 - fresnel);
            bias += visible * fresnel;
        }
        return new double[] {scale / SAMPLES, bias / SAMPLES};
    }

    private static double shadowing(double facing, double k) {
        return facing / (facing * (1 - k) + k + 0.0001);
    }

    private static byte[] build() {
        byte[] texels = new byte[SIZE * SIZE * 4];
        for (int row = 0; row < SIZE; row++) {
            double roughness = 1 - (row + 0.5) / SIZE;
            double alpha = roughness * roughness;
            double[] halfways = halfways(alpha);
            for (int column = 0; column < SIZE; column++) {
                double[] split = integrate((column + 0.5) / SIZE, alpha / 2, halfways);
                int at = (row * SIZE + column) * 4;
                texels[at] = quantise(split[0]);
                texels[at + 1] = quantise(split[1]);
                texels[at + 3] = (byte) 255;
            }
        }
        return texels;
    }

    private static byte quantise(double value) {
        return (byte) Math.round(Math.clamp(value, 0, 1) * 255);
    }

    private static float texel(int column, int row, int channel) {
        return (TEXELS[(row * SIZE + column) * 4 + channel] & 0xFF) / 255f;
    }

    private static float lerp(float from, float to, float share) {
        return from + (to - from) * share;
    }
}
