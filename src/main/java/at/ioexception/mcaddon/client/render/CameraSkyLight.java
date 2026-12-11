package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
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
        UnderwaterSky.tick(client);
        if (client.level == null) {
            easedIn = null;
            return;
        }
        float target = client.level.getBrightness(LightLayer.SKY, Platform.mainCamera(client).blockPosition()) / 16f;
        eased = easedIn == client.level ? eased + (target - eased) * PER_TICK : target;
        easedIn = client.level;
    }

    /** Java's sun angle in degrees at the camera, which Java turns the sun by as it draws the sky. */
    public static float sunAngle() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return 0f;

        return Platform.mainCamera(client).attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE,
            client.getDeltaTracker().getGameTimeDeltaPartialTick(false));
    }

    /** The light the air takes from all around ({@link SurfaceLight.Ambient#scattered}), linear. */
    public static Vector3f airAmbient(ClientLevel level, Camera camera) {
        if (!level.dimensionType().hasSkyLight()) return new Vector3f();
        return ambient().scattered(level.getBrightness(LightLayer.SKY, camera.blockPosition()) / 16f);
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
        float rain = level == null ? 0 : level.getRainLevel(partialTicks);
        return VibrantSettings.active().sky().wholeWorld()
            .directional(Platform.skyLight(camera, partialTicks), tick, sunAngle, rain).mul((float) Math.PI);
    }

    /**
     * Bedrock's ambient terms now: the sky colour of the camera biome's own temperature (whether Bedrock
     * lowers it with height or blends it across biomes is not known), the whole-world lighting's sky
     * strength and floor at this time of day, and the eased sky light. The camera in water changes the
     * colour (`UnderwaterSky`).
     */
    public static SurfaceLight.Ambient ambient() {
        Minecraft client = Minecraft.getInstance();
        LightingDefinition lighting = VibrantSettings.active().sky().wholeWorld();
        if (client.level == null) return SurfaceLight.Ambient.VANILLA;
        Camera camera = Platform.mainCamera(client);
        int tick = (int) Math.floorMod(Platform.dayTime(client.level), 24000L);
        float sunAngle = (float) Math.toRadians(camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE, 1));
        float temperature = client.level.getBiome(camera.blockPosition()).value().getBaseTemperature();
        LightingDefinition.Ambient floor = lighting.ambient(tick);
        return new SurfaceLight.Ambient(UnderwaterSky.colour(SurfaceLight.Ambient.skyColour(temperature)),
            lighting.skyStrength(Platform.skyLight(camera, 1), tick, sunAngle),
            new Vector3f(floor.red(), floor.green(), floor.blue()), floor.illuminance(), eased);
    }
}
