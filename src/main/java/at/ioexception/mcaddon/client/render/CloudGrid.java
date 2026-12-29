package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.pbr.CloudLight;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.minecraft.client.multiplayer.ClientLevel;

import java.nio.FloatBuffer;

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


    /**
     * How the pack draws and lights the clouds where the dimension has sky light, and whether they
     * shade the sun: Bedrock's clouds cast no shadow while the sun is below the horizon, the moon's
     * light included.
     */
    static void writeState(FloatBuffer state, StateRows.Tick tick) {
        ClientLevel level = tick.level();
        if (!level.dimensionType().hasSkyLight()) return;

        int dayTick = (int) Math.floorMod(Platform.dayTime(level), 24000L);
        StateSlot.CLOUD_COLOUR.put(state, CloudLight.colour(dayTick, level.getRainLevel(1), level.getThunderLevel(1)));
        StateSlot.CLOUD_FOG_REACH.put(state,
            CloudLight.fogReach(WeatherWeights.weight(), PlayerFog.renderDistanceBlocks()));
        Float clouds = PlatformRender.cloudHeight(tick.client(), tick.camera(), 1);
        if (clouds == null) return;

        StateSlot.CLOUD_DRIFT.put(state, driftCells(level.getGameTime()));
        StateSlot.CLOUD_BOTTOM.put(state, clouds);
        StateSlot.CLOUDS_DRAWN.put(state, 1);
        StateSlot.CLOUD_REACH.put(state, tick.client().options.cloudRange().get() * 16f);
        if (VibrantVisuals.SUN_SHADOWS.on() && Math.cos(Math.toRadians(CameraSkyLight.sunAngle())) > 0) {
            ShadowQuality shadowQuality = ShadowQuality.OPTION.get();
            StateSlot.CLOUDS_SHADE.put(state, 1);
            StateSlot.SURFACE_CLOUD_EDGE.put(state, shadowQuality.cloudEdge());
            StateSlot.AIR_CLOUD_EDGE.put(state, shadowQuality.airCloudEdge(VolumetricFogQuality.OPTION.get()));
        }
    }
}
