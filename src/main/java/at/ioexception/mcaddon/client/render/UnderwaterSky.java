package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.bedrock.pbr.UnderwaterAmbient;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;

/**
 * The sky's colour while the camera is in water, as Bedrock eases it ({@link UnderwaterAmbient}), moved
 * on once per client tick and once per drawn frame, from the water fog colour in force, the eye block's
 * light and the sky darkening. Out of the water the colour is the air's at once.
 */
public final class UnderwaterSky {
    private static UnderwaterAmbient eased = new UnderwaterAmbient();

    private UnderwaterSky() {
    }

    /** Follows the camera into and out of the water, once per client tick. */
    static void tick(Minecraft client) {
        if (client.level == null || !VibrantVisuals.WATER.on()) {
            eased = new UnderwaterAmbient();
            return;
        }
        Camera camera = PlatformRender.mainCamera(client);
        BlockPos eye = camera.blockPosition();
        int tick = (int) Math.floorMod(Platform.dayTime(client.level), 24000L);
        boolean inWater = inWater(camera);
        eased.tick(PlayerFog.waterColour(client.level, camera), new UnderwaterAmbient.Eye(
            UnderwaterLight.spread(client.level, eye), client.level.getBrightness(LightLayer.BLOCK, eye),
            SurfaceLight.Ambient.skyDarkening(tick),
            inWater && WaterMedia.opticsAround(client.level, camera) != null,
            inWater || inLavaOrPowderSnow(camera), client.level.dimension() == Level.END));
    }

    /** Moves the colour on one drawn frame of `seconds` of real time. */
    public static void frame(float seconds) {
        eased.frame(seconds);
    }

    /** Whether the colour stands where it will stay: out of the water, or done easing in and toward its target. */
    public static boolean settled() {
        return eased.settled();
    }

    /** Whether the camera was in water at the last client tick, which is when the colour eases in. */
    public static boolean underWater() {
        return eased.shown() != null;
    }

    /** `Sky.rgb` now, from the colour in the air. */
    static Vector3f colour(Vector3f air) {
        Vector3f shown = eased.shown();
        return shown == null ? air : shown;
    }

    /** Whether the camera is in lava or powder snow, where Bedrock swaps in the teal zenith and horizon too. */
    public static boolean inLavaOrPowderSnow(Camera camera) {
        FogType fluid = fluidAt(camera);
        return fluid == FogType.LAVA || fluid == FogType.POWDER_SNOW;
    }

    private static boolean inWater(Camera camera) {
        return fluidAt(camera) == FogType.WATER;
    }

    private static FogType fluidAt(Camera camera) {
        //? if >=26.4 {
        /*return camera.getFogType();
        *///?} else {
        return camera.getFluidInCamera();
        //?}
    }
}
