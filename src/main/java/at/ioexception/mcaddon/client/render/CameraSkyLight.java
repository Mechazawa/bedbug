package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.mixin.BiomeTemperatureAccessor;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.nio.FloatBuffer;

/**
 * The camera's sky light as Bedrock eases it, read from the Bedrock client 1.26.65.1: the level over
 * 16, moved toward the level at the camera by `1 - exp(-1.10 t)` over `t` seconds of real time.
 * Bedrock's sky ambient falls with the fifth power of a pixel's sky light where it is nothing and the
 * third where it is one. It starts at the camera's level in each new level, where Bedrock's start is
 * not known.
 */
public final class CameraSkyLight {
    private static final float PER_TICK = 1 - (float) Math.exp(-1.10 / 20.0);

    private static Level easedIn;
    private static Lit lit;
    /** The client ticks counted, so the lighting is worked out again on each, a biome changing under it. */
    private static long ticks;
    private static float eased = 15 / 16f;
    private static int skyLevel = 15;

    private CameraSkyLight() {
    }

    /** Eases the level once per client tick, ahead of the passes that read it. */
    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(CameraSkyLight::tick);
    }

    private static void tick(Minecraft client) {
        ticks++;
        UnderwaterSky.tick(client);
        if (client.level == null) {
            easedIn = null;
            return;
        }
        BlockPos camera = PlatformRender.mainCamera(client).blockPosition();
        skyLevel = VibrantVisuals.WATER.on() ? UnderwaterLight.spread(client.level, camera)
            : client.level.getBrightness(LightLayer.SKY, camera);
        float target = skyLevel / 16f;
        eased = easedIn == client.level ? eased + (target - eased) * PER_TICK : target;
        easedIn = client.level;
    }

    /**
     * The sky light at the camera's block at the last client tick, from 0 to 15. With the Water option on
     * it is the light Bedrock leaves in water (`UnderwaterLight.spread`).
     */
    public static int level() {
        return skyLevel;
    }

    /** Java's sun angle in degrees at the camera, which Java turns the sun by as it draws the sky. */
    public static float sunAngle() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return 0f;

        return PlatformRender.mainCamera(client).attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE,
            client.getDeltaTracker().getGameTimeDeltaPartialTick(false));
    }

    /** The light the air takes from all around ({@link SurfaceLight.Ambient#scattered}), linear. */
    public static Vector3f airAmbient(ClientLevel level, Camera camera) {
        if (!level.dimensionType().hasSkyLight()) return new Vector3f();
        return ambient().scattered(level.getBrightness(LightLayer.SKY, camera.blockPosition()) / 16f);
    }

    /**
     * The sun's or the moon's radiance at the camera, π times Java's sky light colour and factor, in the
     * hue of the sun or the moon ({@link LightingDefinition.Moment#directional}).
     */
    public static Vector3f directional(Camera camera, float partialTicks) {
        return lighting(camera, partialTicks).directional().mul((float) Math.PI);
    }

    /**
     * Bedrock's ambient terms now: the sky colour the camera block's client biome states, its bytes over
     * 255, else the sky colour of the temperature at the camera's block, the biome's own lowered by
     * 0.00125 a block above 17 blocks over the sea with Java's temperature noise, as Bedrock lowers it
     * (both read from the Bedrock client 1.26.65.1), the sky strength and floor of the
     * lighting around the camera, and the eased sky light. The camera in water changes the colour
     * (`UnderwaterSky`).
     */
    public static SurfaceLight.Ambient ambient() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return SurfaceLight.Ambient.VANILLA;
        Camera camera = PlatformRender.mainCamera(client);
        BlockPos block = camera.blockPosition();
        Holder<Biome> biome = client.level.getBiome(block);
        Vector3f stated = VibrantSettings.active().sky().skyColour(biome);
        Vector3f sky = stated != null ? stated : SurfaceLight.Ambient.skyColour(((BiomeTemperatureAccessor) (Object)
            biome.value()).mcaddon$temperatureAt(block, client.level.getSeaLevel()));
        LightingDefinition.Moment lighting = lighting(camera, 1);
        LightingDefinition.Ambient floor = lighting.floor();
        return new SurfaceLight.Ambient(UnderwaterSky.colour(sky),
            lighting.skyStrength(), lighting.skyIntensity(),
            new Vector3f(floor.red(), floor.green(), floor.blue()), floor.illuminance(),
            eased);
    }

    /**
     * The lighting around the camera: the collection each biome around it names
     * ({@link SkyScattering.Atmospheres#lighting}), at this moment, blended over the corners of the
     * cell holding the camera ({@link BiomeCorners}), as Bedrock blends its lighting.
     */
    public static LightingDefinition.Moment lighting(Camera camera, float partialTicks) {
        Minecraft client = Minecraft.getInstance();
        SkyScattering.Atmospheres settings = VibrantSettings.active().sky();
        Vector3f skyLight = PlatformRender.skyLight(camera, partialTicks);
        if (!(client.level instanceof ClientLevel level)) {
            LightingDefinition wholeWorld = settings.wholeWorld();
            return wholeWorld.at(skyLight, 0, 0, 0, wholeWorld.ambient(0).illuminance());
        }
        int tick = (int) Math.floorMod(Platform.dayTime(level), 24000L);
        float sunAngle = (float) Math.toRadians(camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE,
            partialTicks));
        float weather = WeatherWeights.weight();
        Vec3 position = camera.position();
        Lit last = lit;
        if (last != null && last.clientTick() == ticks
            && last.holds(settings, level, position, skyLight, tick, sunAngle, weather)) {
            return last.moment();
        }

        float worldAmbient = settings.wholeWorld().ambient(tick).illuminance();
        LightingDefinition.Moment.Blend blend = new LightingDefinition.Moment.Blend();
        BiomeCorners.around(level, position).corners().forEach(corner -> blend.add(
            settings.lighting(corner.biome()).at(skyLight, tick, sunAngle, weather, worldAmbient), corner.weight()));
        LightingDefinition.Moment moment = blend.result();
        if (moment == null) moment = settings.wholeWorld().at(skyLight, tick, sunAngle, weather, worldAmbient);
        lit = new Lit(ticks, settings, level, position, skyLight, tick, sunAngle, weather, moment);
        return moment;
    }

    private record Lit(long clientTick, SkyScattering.Atmospheres settings, Level level, Vec3 position,
        Vector3f skyLight, int tick, float sunAngle, float rain, LightingDefinition.Moment moment) {
        boolean holds(SkyScattering.Atmospheres otherSettings, Level otherLevel, Vec3 otherPosition,
            Vector3f otherSkyLight, int otherTick, float otherSun, float otherRain) {
            return settings == otherSettings && level == otherLevel && position.equals(otherPosition)
                && skyLight.equals(otherSkyLight) && tick == otherTick && sunAngle == otherSun && rain == otherRain;
        }
    }


    /** Bedrock's ambient terms ({@link #ambient}), which hold outside a world too. */
    static void writeAmbient(FloatBuffer state, StateRows.Tick tick) {
        SurfaceLight.Ambient ambient = ambient();
        StateSlot.SKY_INTENSITY.put(state, ambient.skyIntensity());
        StateSlot.SKY_STRENGTH.put(state, ambient.skyStrength());
        StateSlot.CAMERA_SKY.put(state, ambient.cameraSky());
        StateSlot.AMBIENT_FLOOR.put(state, ambient.floorColour().x, ambient.floorColour().y,
            ambient.floorColour().z, ambient.floorLux());
    }

    /** The directional light where the dimension has sky light, and the light the air and the sky take. */
    static void writeLight(FloatBuffer state, StateRows.Tick tick) {
        Camera camera = tick.camera();
        if (tick.level().dimensionType().hasSkyLight()) {
            Vector3f directional = directional(camera, 1);
            StateSlot.DIRECTIONAL_LIGHT.put(state, directional.x, directional.y, directional.z);
            LightingDefinition.Moment lighting = lighting(camera, 1);
            StateSlot.DIRECTIONAL_HUE.put(state, lighting.hue().x, lighting.hue().y, lighting.hue().z);
            StateSlot.DIRECTIONAL_BRIGHTNESS.put(state, lighting.brightness());
        }
        Vector3f air = airAmbient(tick.level(), camera);
        StateSlot.AIR_AMBIENT.put(state, air.x, air.y, air.z);
        StateSlot.EMISSIVE_DESATURATION.put(state, lighting(camera, 1).emissiveDesaturation());
        Vector3f sky = ambient().skyColour();
        StateSlot.SKY_COLOUR.put(state, sky.x, sky.y, sky.z);
    }
}
