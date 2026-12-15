package at.ioexception.mcaddon.bedrock.water;

import java.util.Random;

/**
 * The motes Bedrock's weather pass draws under water, as it moves them (FINDINGS-RE sections 63.3,
 * 63.5 and 75.3, read from the Bedrock client 1.26.65.1). There are ten layers, each a field of motes
 * that repeats every {@link #PERIOD} blocks. Each layer has a speed factor `s` from 0.75 to 1.25 and a
 * wind share `v` from 0.5 to 1, and a random place to start. Once a game tick every layer moves by
 * `s v 0.01 W`, `W` being a wind shared by all layers that turns with game time in seconds times 0.1,
 * its height a tenth of its width, plus a turbulence of its own a hundredth as strong, its height also
 * a tenth. Each drawn frame a layer stands at the partial tick's share of the way from where the last
 * tick left it to where this one put it, wrapped into one period (63.5). A mote is drawn along the way
 * its layer moves.
 *
 * <p>Decided here, since the client's noise constants were not read: the wind turns across the ground
 * by three octaves of gradient noise and its strength strays by a share of itself by three more, which
 * keeps the speed over ten seconds within the spread Bedrock showed (0.065 to 0.126 blocks a second),
 * scaled so the motes drift at Bedrock's measured mean of 0.0049 blocks a tick (0.097 blocks a
 * second). Three octaves of noise per axis, as Bedrock names them, stood still now and then.
 */
public final class MoteDrift {
    public static final int LAYERS = 10;
    public static final float PERIOD = 30;
    /** The texels a layer takes in the shader pack's state: its place and the way it moves. */
    public static final int SLOTS_PER_LAYER = 6;

    /** `P4` of Bedrock's mote kind, the share of the wind a layer takes. */
    private static final double WIND_SHARE = 0.01;
    private static final double TURBULENCE_SHARE = 0.01;
    private static final double WIND_RATE = 0.1 / 20;
    private static final double WIND_HEIGHT = 0.1;
    /** The wind's strength, which puts the mean drift at 0.0049 blocks a tick. */
    static final double WIND_SCALE = 0.653;
    /** How far the wind's strength strays either way, as a share of it. */
    private static final double WIND_SWAY = 0.5;
    private static final int OCTAVES = 3;
    private static final double GOLDEN = 0.6180339887;
    private static final double TINY = 1e-4 * WIND_SHARE;

    private final long seed;
    private final double[] speed = new double[LAYERS];
    private final double[] share = new double[LAYERS];
    private final double[][] place = new double[LAYERS][3];
    private final double[][] phase = new double[LAYERS][3];
    private final double[][] heading = new double[LAYERS][3];
    /** How far each layer moved on the last tick, unwrapped. */
    private final double[][] step = new double[LAYERS][3];

    public MoteDrift(long seed) {
        this.seed = seed;
        restart();
    }

    /** Puts every layer back where it started, as a new drift of the same seed stands. */
    public void restart() {
        Random random = new Random(seed);
        for (int layer = 0; layer < LAYERS; layer++) {
            speed[layer] = 0.75 + 0.5 * random.nextDouble();
            share[layer] = 0.5 + 0.5 * random.nextDouble();
            for (int axis = 0; axis < 3; axis++) {
                place[layer][axis] = PERIOD * random.nextDouble();
                phase[layer][axis] = 10 * random.nextDouble();
                step[layer][axis] = 0;
            }
        }
    }

    /** Moves every layer on by one game tick, the tick `gameTime`. */
    public void tick(long gameTime) {
        double time = gameTime * WIND_RATE;
        double turn = 2 * Math.PI * noise(time, 0);
        double strength = 1 + WIND_SWAY * noise(time, 2);
        double[] wind = {strength * Math.cos(turn), WIND_HEIGHT * noise(time, 1), strength * Math.sin(turn)};
        for (int layer = 0; layer < LAYERS; layer++) {
            double[] velocity = new double[3];
            double length = 0;
            for (int axis = 0; axis < 3; axis++) {
                velocity[axis] = speed[layer] * share[layer] * WIND_SHARE * WIND_SCALE * wind[axis]
                    + share[layer] * WIND_SHARE * TURBULENCE_SHARE * (axis == 1 ? WIND_HEIGHT : 1)
                    * noise(time + phase[layer][axis], 3 + axis);
                place[layer][axis] = wrap(place[layer][axis] + velocity[axis]);
                step[layer][axis] = velocity[axis];
                length += velocity[axis] * velocity[axis];
            }
            length = Math.sqrt(length);
            for (int axis = 0; axis < 3; axis++) {
                heading[layer][axis] = length < TINY ? 0 : velocity[axis] / length;
            }
        }
    }

    /** Where `layer`'s field starts, each axis from nothing to {@link #PERIOD}. */
    public double[] place(int layer) {
        return place[layer].clone();
    }

    /**
     * Each layer's place a `partialTick` share of the way through the last tick's move, and the unit way
     * it moves, {@link #SLOTS_PER_LAYER} floats a layer.
     */
    public float[] slots(float partialTick) {
        float[] slots = new float[LAYERS * SLOTS_PER_LAYER];
        for (int layer = 0; layer < LAYERS; layer++) {
            for (int axis = 0; axis < 3; axis++) {
                slots[layer * SLOTS_PER_LAYER + axis] =
                    (float) wrap(place[layer][axis] - (1 - partialTick) * step[layer][axis]);
                slots[layer * SLOTS_PER_LAYER + 3 + axis] = (float) heading[layer][axis];
            }
        }
        return slots;
    }

    private static double wrap(double at) {
        return at - PERIOD * Math.floor(at / PERIOD);
    }

    /** Three octaves of gradient noise at `at`, the octaves halving in strength, about -1 to 1. */
    private double noise(double at, int stream) {
        double sum = 0;
        double strength = 1;
        double frequency = 1;
        for (int octave = 0; octave < OCTAVES; octave++) {
            // Gradient noise is nothing on its lattice, so each octave of each axis is shifted off the
            // others' lattice, or the wind would stand still on every whole step of its time.
            int index = stream * OCTAVES + octave;
            sum += strength * gradient(at * frequency + index * GOLDEN, index);
            strength *= 0.5;
            frequency *= 2;
        }
        return sum;
    }

    private double gradient(double at, int stream) {
        long cell = (long) Math.floor(at);
        double offset = at - cell;
        double fade = offset * offset * offset * (offset * (offset * 6 - 15) + 10);
        double before = slope(cell, stream) * offset;
        double after = slope(cell + 1, stream) * (offset - 1);
        return 2 * (before + (after - before) * fade);
    }

    private double slope(long cell, int stream) {
        long bits = (cell * 0x9E3779B97F4A7C15L) ^ (seed + stream * 0xBF58476D1CE4E5B9L);
        bits ^= bits >>> 31;
        bits *= 0x94D049BB133111EBL;
        bits ^= bits >>> 29;
        return (bits >>> 11) * 0x1.0p-53 * 2 - 1;
    }
}
