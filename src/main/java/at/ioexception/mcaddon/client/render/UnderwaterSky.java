package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;

/**
 * The sky's colour while the camera is in water ({@link SurfaceLight.Ambient#underWater}), as Bedrock
 * eases it. Its target is worked out once per client tick from the water fog colour in force, the
 * eye block's light and the sky darkening, and the colour moves straight toward it at 1.2 a second, a
 * time constant of about 0.83 seconds (read from the Bedrock client 1.26.65.1, FINDINGS-RE section
 * 36.6).
 *
 * As the eye goes under, the colour takes the target at once at 0.17 of its level; the level rises by
 * 4.7 % of the whole a second to 95 %, then moves the rest of the way with a time constant of 10.5
 * seconds, and is put at the whole once within 0.3 % of it or 30 seconds after the eye went under
 * (FINDINGS-RE section 21.10, which a later reading did not measure again). Out of the water the
 * colour is the air's at once.
 */
public final class UnderwaterSky {
    private static final float FIRST = 0.17f;
    private static final float RISE_PER_TICK = 0.047f / 20;
    private static final float RISEN = 0.95f;
    private static final float SETTLE_PER_TICK = 1 - (float) Math.exp(-1 / (20 * 10.5));
    private static final float CLOSE = 0.003f;
    private static final int SETTLED_TICKS = 30 * 20;
    private static final float EASE_PER_TICK = 1 - (float) Math.exp(-1.2 / 20);
    /** How near its target the eased colour has to be for it to count as settled. */
    private static final float SETTLED_GAP = 1e-4f;

    private static Vector3f target;
    private static Vector3f shown;
    private static float share;
    private static int ticksUnder;

    private UnderwaterSky() {
    }

    /** Follows the camera into and out of the water, once per client tick. */
    static void tick(Minecraft client) {
        target = under(client);
        if (target == null) {
            ticksUnder = 0;
            shown = null;
            return;
        }
        if (ticksUnder == 0) {
            shown = new Vector3f(target);
            share = FIRST;
        } else {
            shown.lerp(target, EASE_PER_TICK);
            share = share < RISEN ? Math.min(share + RISE_PER_TICK, RISEN) : share + (1 - share) * SETTLE_PER_TICK;
        }
        ticksUnder++;
        if (1 - share < CLOSE || ticksUnder >= SETTLED_TICKS) share = 1;
    }

    /** Whether the colour stands where it will stay: out of the water, or done easing in and toward its target. */
    public static boolean settled() {
        return target == null || share >= 1 && shown.distance(target) < SETTLED_GAP;
    }

    /** Whether the camera was in water at the last client tick, which is when the colour eases in. */
    public static boolean underWater() {
        return target != null;
    }

    /** `Sky.rgb` now, from the colour in the air. */
    static Vector3f colour(Vector3f air) {
        return shown == null ? air : new Vector3f(shown).mul(share);
    }

    /** The colour the camera's water eases toward, or null where it is in none or no pack states any. */
    private static Vector3f under(Minecraft client) {
        if (client.level == null || !VibrantVisuals.WATER.on()) return null;
        Camera camera = Platform.mainCamera(client);
        //? if >=26.4 {
        /*if (camera.getFogType() != FogType.WATER) return null;
        *///?} else {
        if (camera.getFluidInCamera() != FogType.WATER) return null;
        //?}
        if (WaterMedia.opticsAround(client.level, camera) == null) return null;
        BlockPos eye = camera.blockPosition();
        int tick = (int) Math.floorMod(Platform.dayTime(client.level), 24000L);
        return SurfaceLight.Ambient.underWater(PlayerFog.waterColour(client.level, camera),
            UnderwaterLight.spread(client.level, eye), client.level.getBrightness(LightLayer.BLOCK, eye),
            SurfaceLight.Ambient.skyDarkening(tick));
    }
}
