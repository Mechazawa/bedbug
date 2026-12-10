package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;

/**
 * The camera's sky light as Bedrock eases it, read from the Bedrock client 1.26.65.1: the level over
 * 16, moved toward the level at the camera by `1 - exp(-t)` over `t` seconds, about 1/e a second.
 * Bedrock's sky ambient falls with the fifth power of a pixel's sky light where it is nothing and the
 * third where it is one. It starts at the camera's level in each new level, where Bedrock's start is
 * not known.
 */
public final class CameraSkyLight {
    private static final float PER_TICK = 1 - (float) Math.exp(-1 / 20.0);

    private static Level easedIn;
    private static float eased = 15 / 16f;

    private CameraSkyLight() {
    }

    /** Eases the level once per client tick, ahead of the passes that read it. */
    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(CameraSkyLight::tick);
    }

    private static void tick(Minecraft client) {
        if (client.level == null) {
            easedIn = null;
            return;
        }
        float target = client.level.getBrightness(LightLayer.SKY, Platform.mainCamera(client).blockPosition()) / 16f;
        eased = easedIn == client.level ? eased + (target - eased) * PER_TICK : target;
        easedIn = client.level;
    }

    /**
     * The sun's or the moon's radiance at the camera, π times Java's sky light colour and factor, in the
     * hue of the sun or the moon ({@link LightingDefinition#directional}).
     */
    public static Vector3f directional(Camera camera, float partialTicks) {
        Level level = Minecraft.getInstance().level;
        int tick = level == null ? 0 : (int) Math.floorMod(Platform.dayTime(level), 24000L);
        float sunAngle = (float) Math.toRadians(camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE,
            partialTicks));
        return VibrantSettings.active().sky().wholeWorld()
            .directional(Platform.skyLight(camera, partialTicks), tick, sunAngle).mul((float) Math.PI);
    }

    /**
     * Bedrock's ambient terms now: the whole-world lighting's at this time of day, the eased sky light,
     * and the sky's colour, which the camera in water changes.
     */
    public static SurfaceLight.Ambient ambient() {
        Minecraft client = Minecraft.getInstance();
        LightingDefinition lighting = VibrantSettings.active().sky().wholeWorld();
        int tick = client.level == null ? 0 : (int) Math.floorMod(Platform.dayTime(client.level), 24000L);
        LightingDefinition.Ambient floor = lighting.ambient(tick);
        return new SurfaceLight.Ambient(lighting.skyIntensity(),
            new Vector3f(floor.red(), floor.green(), floor.blue()), floor.illuminance(), eased,
            underWater(client) ? SurfaceLight.Ambient.UNDER_WATER : SurfaceLight.Ambient.SKY);
    }

    private static boolean underWater(Minecraft client) {
        if (client.level == null || !VibrantVisuals.WATER.on()) return false;
        //? if >=26.4 {
        /*return Platform.mainCamera(client).getFogType() == FogType.WATER;
        *///?} else {
        return Platform.mainCamera(client).getFluidInCamera() == FogType.WATER;
        //?}
    }
}
