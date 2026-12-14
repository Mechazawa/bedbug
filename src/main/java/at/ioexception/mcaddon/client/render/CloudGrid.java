package at.ioexception.mcaddon.client.render;

/**
 * Where Bedrock lays its clouds, read from the Bedrock client 1.26.65.1 (FINDINGS-RE section 64): a
 * texel of `clouds.png` is a cell of 16 blocks, its rows start at z 0, and its columns drift 0.02
 * blocks a tick toward -x. A world column at `x` lies in column `floor((x + 0.02 t) / 16)` at tick
 * `t`, and a row at `z` in `floor(z / 16)`, both wrapped round the texture. Java draws its clouds on
 * this grid while Bedbug Vibrant draws the world, and the pack's cloud shadow reads the same cells.
 */
public final class CloudGrid {
    public static final float CELL = 16;
    public static final float DRIFT_PER_TICK = 0.02f;
    public static final long TICKS_PER_CELL = Math.round(CELL / DRIFT_PER_TICK);
    /** A whole number of rounds of every power of two texture up to 4096 cells wide. */
    private static final long DRIFT_PERIOD = 4096L * TICKS_PER_CELL;

    private CloudGrid() {
    }

    /** How far the columns have drifted at `gameTime`, in cells, kept a small float. */
    public static float driftCells(long gameTime) {
        return (float) Math.floorMod(gameTime, DRIFT_PERIOD) / TICKS_PER_CELL;
    }
}
