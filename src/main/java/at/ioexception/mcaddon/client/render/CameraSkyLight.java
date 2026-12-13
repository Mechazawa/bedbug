package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.bedrock.fog.Volumetric;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.mixin.BiomeTemperatureAccessor;
import at.ioexception.mcaddon.platform.Platform;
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

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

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
    private static Lit lit;
    /**
     * How far across the lighting of the biomes around the camera is blended. Bedrock blends its
     * lighting collections over about 45 blocks of a pale garden's edge (read from the Bedrock client
     * 1.26.65.1), wider than its sky's; the tent's width is decided here from that and the pairs.
     */
    private static final int BLEND_BLOCKS = 48;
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
        BlockPos camera = Platform.mainCamera(client).blockPosition();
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
        Camera camera = Platform.mainCamera(client);
        BlockPos block = camera.blockPosition();
        Holder<Biome> biome = client.level.getBiome(block);
        Vector3f stated = VibrantSettings.active().sky().skyColour(biome);
        Vector3f sky = stated != null ? stated : SurfaceLight.Ambient.skyColour(((BiomeTemperatureAccessor) (Object)
            biome.value()).mcaddon$temperatureAt(block, client.level.getSeaLevel()));
        LightingDefinition.Moment lighting = lighting(camera, 1);
        LightingDefinition.Ambient floor = lighting.floor();
        return new SurfaceLight.Ambient(UnderwaterSky.colour(sky),
            lighting.skyStrength(), new Vector3f(floor.red(), floor.green(), floor.blue()), floor.illuminance(),
            eased);
    }

    /**
     * The lighting around the camera: the collection each biome around it names
     * ({@link SkyScattering.Atmospheres#lighting}), at this moment, blended across the camera's
     * surroundings by {@link #weighAcross}, as Bedrock blends its lighting by the viewer's place.
     */
    public static LightingDefinition.Moment lighting(Camera camera, float partialTicks) {
        Minecraft client = Minecraft.getInstance();
        SkyScattering.Atmospheres settings = VibrantSettings.active().sky();
        Vector3f skyLight = Platform.skyLight(camera, partialTicks);
        if (!(client.level instanceof ClientLevel level)) {
            return settings.wholeWorld().at(skyLight, 0, 0, 0);
        }
        int tick = (int) Math.floorMod(Platform.dayTime(level), 24000L);
        float sunAngle = (float) Math.toRadians(camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE,
            partialTicks));
        float weather = WeatherWeights.tint();
        Vec3 position = camera.position();
        Lit last = lit;
        if (last != null && last.clientTick() == ticks
            && last.holds(settings, level, position, skyLight, tick, sunAngle, weather)) {
            return last.moment();
        }

        LightingDefinition.Moment.Blend blend = new LightingDefinition.Moment.Blend();
        Map<Holder<Biome>, Float> weights = new IdentityHashMap<>();
        weighAcross(level, position, (biome, weight) -> weights.merge(biome, weight, Float::sum));
        weights.forEach((biome, weight) -> blend.add(settings.lighting(biome).at(skyLight, tick, sunAngle, weather),
            weight));
        LightingDefinition.Moment moment = blend.result();
        if (moment == null) moment = settings.wholeWorld().at(skyLight, tick, sunAngle, weather);
        lit = new Lit(ticks, settings, level, position, skyLight, tick, sunAngle, weather, moment);
        return moment;
    }

    /**
     * The volumetric air around the camera: the air each biome around it holds
     * ({@link PlayerFog#volumetric}), mixed by {@link #weighAcross}'s weights, a biome holding none
     * counting as clear air. Bedrock's volume takes one air for the whole frame, mixed on the CPU by
     * the viewer's place: at the edge of a forest beside a taiga it held half the taiga's air (read
     * from the Bedrock client 1.26.65.1). A pushed fog's air is every biome's, so it stands whole.
     */
    public static Volumetric.Volume airAround(ClientLevel level, Vec3 position) {
        Map<Holder<Biome>, Float> places = new IdentityHashMap<>();
        weighAcross(level, position, (biome, weight) -> places.merge(biome, weight, Float::sum));
        Map<Volumetric.Volume, Float> airs = new IdentityHashMap<>();
        float total = 0;
        for (Map.Entry<Holder<Biome>, Float> place : places.entrySet()) {
            total += place.getValue();
            Volumetric.Volume air = PlayerFog.volumetric(place.getKey(), "air");
            if (air != null) airs.merge(air, place.getValue(), Float::sum);
        }
        return Volumetric.Volume.blend(airs, total);
    }

    /**
     * The biomes around the camera at its height, each four block cell within {@link #BLEND_BLOCKS} across
     * weighed by a tent falling to nothing a cell past that, along each axis.
     */
    private static void weighAcross(ClientLevel level, Vec3 position, BiConsumer<Holder<Biome>, Float> into) {
        int cells = BLEND_BLOCKS / 4;
        int quartX = (int) Math.floor(position.x / 4);
        int quartY = (int) Math.floor(position.y / 4);
        int quartZ = (int) Math.floor(position.z / 4);
        double reach = cells + 1;
        for (int x = -cells; x <= cells; x++) {
            double alongX = 1 - Math.abs(quartX + x + 0.5 - position.x / 4) / reach;
            for (int z = -cells; z <= cells; z++) {
                double alongZ = 1 - Math.abs(quartZ + z + 0.5 - position.z / 4) / reach;
                if (alongX <= 0 || alongZ <= 0) continue;
                into.accept(ColourGrading.biomeOf(level, quartX + x, quartY, quartZ + z), (float) (alongX * alongZ));
            }
        }
    }

    private record Lit(long clientTick, SkyScattering.Atmospheres settings, Level level, Vec3 position,
        Vector3f skyLight, int tick, float sunAngle, float rain, LightingDefinition.Moment moment) {
        boolean holds(SkyScattering.Atmospheres otherSettings, Level otherLevel, Vec3 otherPosition,
            Vector3f otherSkyLight, int otherTick, float otherSun, float otherRain) {
            return settings == otherSettings && level == otherLevel && position.equals(otherPosition)
                && skyLight.equals(otherSkyLight) && tick == otherTick && sunAngle == otherSun && rain == otherRain;
        }
    }
}
