package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;

/**
 * The sky's colour while the camera is in water, as Bedrock eases it, read from the Bedrock client
 * 1.26.65.1 (FINDINGS-RE section 21.10). As the eye goes under, the colour takes the water's hue at
 * once, at 0.17 of its level; the level rises by 4.7 % of the whole a second to 95 %, then moves the
 * rest of the way with a time constant of 10.5 seconds, and is put at the whole once within 0.3 % of
 * it or 30 seconds after the eye went under. Out of the water the colour is the air's at once.
 */
public final class UnderwaterSky {
    private static final float FIRST = 0.17f;
    private static final float RISE_PER_TICK = 0.047f / 20;
    private static final float RISEN = 0.95f;
    private static final float SETTLE_PER_TICK = 1 - (float) Math.exp(-1 / (20 * 10.5));
    private static final float CLOSE = 0.003f;
    private static final int SETTLED_TICKS = 30 * 20;

    private static float[] extinction;
    private static float share;
    private static int ticksUnder;

    private UnderwaterSky() {
    }

    /** Follows the camera into and out of the water, once per client tick. */
    static void tick(Minecraft client) {
        extinction = under(client);
        if (extinction == null) {
            ticksUnder = 0;
            return;
        }
        if (ticksUnder == 0) {
            share = FIRST;
        } else if (share < RISEN) {
            share = Math.min(share + RISE_PER_TICK, RISEN);
        } else {
            share += (1 - share) * SETTLE_PER_TICK;
        }
        ticksUnder++;
        if (1 - share < CLOSE || ticksUnder >= SETTLED_TICKS) share = 1;
    }

    /** Whether the colour stands where it will stay: out of the water, or done easing in. */
    public static boolean settled() {
        return extinction == null || share >= 1;
    }

    /** Whether the camera was in water at the last client tick, which is when the colour eases in. */
    public static boolean underWater() {
        return extinction != null;
    }

    /** `Sky.rgb` now, from the colour in the air. */
    static Vector3f colour(Vector3f air) {
        return extinction == null ? air : SurfaceLight.Ambient.underWater(air, extinction).mul(share);
    }

    /** The extinction of the water the camera is in, or null where it is in none or no pack states any. */
    private static float[] under(Minecraft client) {
        if (client.level == null || !VibrantVisuals.WATER.on()) return null;
        Camera camera = Platform.mainCamera(client);
        //? if >=26.4 {
        /*if (camera.getFogType() != FogType.WATER) return null;
        *///?} else {
        if (camera.getFluidInCamera() != FogType.WATER) return null;
        //?}
        WaterOptics optics = WaterMedia.opticsAround(client.level, camera);
        return optics == null ? null : optics.extinction();
    }
}
