package at.ioexception.mcaddon.bedrock;

import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Bedrock's star field, read from the Bedrock client 1.26.65.1 (FINDINGS-RE 117.3): Java's old star
 * algorithm fed by MT19937 seeded 10842, each draw a 32 bit output over 2^32. Each of 1500 tries draws a
 * point in the cube from -1 to 1 and a half width from 0.15 to 0.25, and keeps the star where the point's
 * squared length lies between 0.01 and 1, at a distance of 100 that way. A kept star then draws its
 * alpha, `floor(255 (0.7 + 0.3 u))`, and its turn about the way to it, `2 pi u`. That keeps 748 stars.
 */
public final class StarField {
    public static final int TRIES = 1500;
    public static final float DISTANCE = 100;
    private static final int SEED = 10842;

    /** Every star, in the order Bedrock lays them out. */
    public static final List<Star> STARS = build();

    private StarField() {
    }

    /**
     * One star: where its middle lies at {@link #DISTANCE}, half its width, its alpha out of 255 and its turn
     * about the way to it in radians.
     */
    public record Star(Vector3f centre, float halfWidth, int alpha, float turn) {
    }

    /**
     * The draws Java's `SkyRenderer.buildStars` asks for, in its order, answered from Bedrock's generator:
     * {@link #position} for each `nextFloat` and {@link #turn} for the `nextDouble` of a kept star, which
     * passes the alpha draw by first. Java's loop then lays out the stars of {@link #STARS}.
     */
    public static final class Draws {
        private final Twister twister = new Twister(SEED);

        public float position() {
            return (float) twister.unit();
        }

        public double turn() {
            twister.unit();
            return twister.unit();
        }
    }

    private static List<Star> build() {
        Twister twister = new Twister(SEED);
        List<Star> stars = new ArrayList<>();
        for (int i = 0; i < TRIES; i++) {
            float x = (float) twister.unit() * 2 - 1;
            float y = (float) twister.unit() * 2 - 1;
            float z = (float) twister.unit() * 2 - 1;
            float halfWidth = 0.15f + (float) twister.unit() * 0.1f;
            float lengthSquared = x * x + y * y + z * z;
            if (lengthSquared <= 0.010000001f || lengthSquared >= 1) continue;
            int alpha = (int) Math.floor(255 * (0.7 + 0.3 * twister.unit()));
            float turn = (float) (twister.unit() * (float) Math.PI * 2);
            stars.add(new Star(new Vector3f(x, y, z).normalize(DISTANCE), halfWidth, alpha, turn));
        }
        return List.copyOf(stars);
    }

    /** MT19937 with the reference `init_genrand` seeding. */
    static final class Twister {
        private static final int N = 624;
        private static final int M = 397;
        private final int[] state = new int[N];
        private int index = N;

        Twister(int seed) {
            state[0] = seed;
            for (int i = 1; i < N; i++) {
                state[i] = 1812433253 * (state[i - 1] ^ state[i - 1] >>> 30) + i;
            }
        }

        /** The next output as an unsigned number. */
        long next() {
            if (index >= N) twist();
            int value = state[index++];
            value ^= value >>> 11;
            value ^= value << 7 & 0x9D2C5680;
            value ^= value << 15 & 0xEFC60000;
            value ^= value >>> 18;
            return value & 0xFFFFFFFFL;
        }

        /** The next output over 2^32, from 0 up to 1. */
        double unit() {
            return next() / 4294967296.0;
        }

        private void twist() {
            for (int i = 0; i < N; i++) {
                int bits = state[i] & 0x80000000 | state[(i + 1) % N] & 0x7FFFFFFF;
                state[i] = state[(i + M) % N] ^ bits >>> 1 ^ ((bits & 1) == 0 ? 0 : 0x9908B0DF);
            }
            index = 0;
        }
    }
}
