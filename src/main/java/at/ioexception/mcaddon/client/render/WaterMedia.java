package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.bedrock.water.WaterFrame;
import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import at.ioexception.mcaddon.bedrock.water.WaterSettings;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biome;
import org.joml.Vector3f;

import java.nio.FloatBuffer;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which water each biome holds, and the water a frame is seen through when the camera is in it.
 *
 * A biome takes the `water/` collection its client biome names through `minecraft:water_identifier`,
 * and else the one in a pack's `water/water.json`, else `minecraft:default_water`. Every one of
 * Bedrock's own biomes names `minecraft:default_water`, so a pack defining that identifier in any
 * file sets the water of the game's own biomes. Where Bedrock's default visuals are held
 * (`MojangDownload.VISUALS`), Mojang's own `minecraft:default_water` lies under every pack's. The fog
 * in force, pushed or the biome's (`PlayerFog.volumetric`), may state a water medium in its
 * `volumetric` block.
 *
 * The water file decides both how the water dims what is seen through it and the light it scatters.
 * A fog's water medium sets only the asymmetry of that light; with no water file it draws
 * `minecraft:default_water` as Mojang states it (`WaterSettings.PURE`).
 *
 * The water around a place is blended across the biomes beside it (`WaterOptics.around`), as
 * Bedrock blends water by where it lies. The light it scatters is the sun's or the moon's and Java's
 * light at each place (`WaterLight`, `water_light.glsl`).
 */
public final class WaterMedia {
    /** Bedrock's naming of the water every one of its own biomes holds. */
    static final String VANILLA = "minecraft:default_water";
    /** Bedrock's water asymmetry where no fog states one (read from the Bedrock client 1.26.65.1). */
    private static final float WATER_G = 0.6f;

    /** The water around the camera as the Bedbug Vibrant shader pack draws it. */
    public record Seen(WaterFrame frame, WaterSettings.Waves waves) {
    }

    /**
     * The caustics every water draws and the image of their texture, or null where the pack names
     * none. Bedrock reads caustics for the whole world, not per biome, so they are those of the water
     * every unnamed biome takes, else of `minecraft:default_water`.
     */
    public record Caustics(WaterSettings.Caustics settings, Path image) {
    }

    /** The water each biome holds and the caustics, read from a set of packs. */
    public static final class Waters {
        private final Map<String, WaterSettings> byBiome;
        private final Map<Holder<Biome>, WaterSettings> byHolder = new IdentityHashMap<>();
        private final WaterSettings unnamed;
        private final WaterSettings vanilla;
        private final Caustics caustics;

        private Waters(Map<String, WaterSettings> byBiome, WaterSettings unnamed, WaterSettings vanilla,
            Caustics caustics) {
            this.byBiome = byBiome;
            this.unnamed = unnamed;
            this.vanilla = vanilla;
            this.caustics = caustics;
        }

        static Waters read(List<ConvertedPack> packs) {
            Map<String, WaterSettings> settings = new HashMap<>();
            Map<String, ConvertedPack> from = new HashMap<>();
            Map<String, String> named = new HashMap<>();
            String wholeWorld = null;

            for (ConvertedPack converted : packs) {
                Map<String, WaterSettings> own = WaterSettings.readAll(converted.pack());
                settings.putAll(own);
                own.keySet().forEach(identifier -> from.put(identifier, converted));
                String packWide = WaterSettings.wholeWorld(converted.pack());
                if (packWide != null) wholeWorld = packWide;
                named.putAll(ClientBiomeDefinition.collectionsNamed(converted.pack(), converted.namespace(),
                    "water_identifier"));
            }

            WaterSettings whole = wholeWorld == null ? null : settings.get(wholeWorld);
            WaterSettings ownDefault = settings.getOrDefault(VANILLA, whole);
            WaterSettings global = whole != null ? whole : ownDefault;
            Map<String, WaterSettings> byBiome = new HashMap<>();
            named.forEach((biome, collection) -> byBiome.put(biome, settings.containsKey(collection)
                ? settings.get(collection) : biome.startsWith("minecraft:") ? ownDefault : global));

            WaterSettings.Caustics stated = global == null ? WaterSettings.Caustics.DEFAULT : global.caustics();
            return new Waters(byBiome, global, ownDefault, new Caustics(stated,
                stated.texture() == null ? null : from.get(global.identifier()).textureFile(stated.texture())));
        }

        public Caustics caustics() {
            return caustics;
        }

        /** The water one biome holds, or null where no pack states any. */
        WaterSettings of(Holder<Biome> biome) {
            return byHolder.computeIfAbsent(biome, holder -> holder.unwrapKey()
                .map(key -> {
                    String name = Platform.idOf(key).toString();
                    if (byBiome.containsKey(name)) return byBiome.get(name);
                    return name.startsWith("minecraft:") ? vanilla : unnamed;
                })
                .orElse(unnamed));
        }
    }

    private WaterMedia() {
    }

    /**
     * The water around the camera, lit by the light at the camera, whether or not the camera is in
     * it; null where no pack states any. The water is blended across the cells around the camera
     * (`WaterOptics.around`), each cell's biome taken at the camera's height. The waves are the
     * camera biome's.
     */
    public static Seen around(ClientLevel level, Camera camera, float partialTick, float reach) {
        BlockPos at = camera.blockPosition();
        WaterOptics optics = opticsAround(level, camera);
        if (optics == null) return null;

        WaterSettings own = VibrantSettings.active().water().of(level.getBiome(at));
        return new Seen(optics.lit(light(level, camera, partialTick), reach),
            own == null ? WaterSettings.Waves.DEFAULT : own.waves());
    }

    /** The water's optics blended across the cells around the camera, or null where no pack states any. */
    public static WaterOptics opticsAround(ClientLevel level, Camera camera) {
        int height = camera.blockPosition().getY();
        return WaterOptics.around(camera.position().x, camera.position().z,
            (cellX, cellZ) -> optics(ColourGrading.biomeAt(level, new BlockPos(cellX << 4, height, cellZ << 4))));
    }

    /**
     * The light the water is lit by, as Bedrock's `PopulateVolume` lights its volume (FINDINGS-RE
     * section 18.1): the sun or the moon at {@link SurfaceLight#DIRECT} of pi times Java's sky light
     * colour, the radiance a lux of Bedrock's light stands for here, and the sky's light from all
     * around at the camera's own sky level as Bedrock leaves it in water (`CameraSkyLight.level`), in the
     * sky's colour of the moment (`CameraSkyLight.ambient`). The asymmetry is that of the water medium
     * of the fog in force round the camera (`PlayerFog.asymmetry`), else Bedrock's 0.6 (read from the
     * Bedrock client 1.26.65.1).
     */
    public static WaterFrame.Light light(ClientLevel level, Camera camera, float partialTick) {
        Vector3f toward = SurfaceLight.lightDirection(camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE,
            partialTick));
        Vector3f sky = level.dimensionType().hasSkyLight()
            ? CameraSkyLight.directional(camera, partialTick) : new Vector3f();
        Vector3f radiance = new Vector3f(sky).mul(SurfaceLight.DIRECT);
        SurfaceLight.Ambient around = CameraSkyLight.ambient();
        Vector3f ambient = around.scattered(CameraSkyLight.level() / 16f)
            .mul(SurfaceLight.DIRECT);
        return new WaterFrame.Light(PlayerFog.asymmetry(level, camera.blockPosition(), "water", WATER_G),
            new float[] {toward.x, toward.y, toward.z}, new float[] {radiance.x, radiance.y, radiance.z},
            new float[] {ambient.x, ambient.y, ambient.z});
    }

    /**
     * The water one biome holds as the Bedbug Vibrant pack reads it, or null where neither a water file nor a fog's
     * water medium is stated. A fog's water medium sets only the water's asymmetry (`light`): the
     * client reads the water's scattering per biome from its water file while it blends biomes, as it
     * does on PC, and a biome no water file reaches takes `minecraft:default_water`.
     */
    public static WaterOptics optics(Holder<Biome> biome) {
        WaterSettings settings = VibrantSettings.active().water().of(biome);
        if (settings != null) return settings.optics();
        return PlayerFog.volumetric(biome, "water") == null ? null : WaterSettings.PURE.optics();
    }


    /**
     * The water around the camera, where a pack states one, and while the Water part draws, the images
     * of the water around the camera ({@link WaterBiomes}, {@link WaterLight}) and its light and fog.
     */
    static void writeState(FloatBuffer state, StateRows.Tick tick) {
        ClientLevel level = tick.level();
        Camera camera = tick.camera();
        float reach = PlayerFog.renderDistanceBlocks();
        Seen water = around(level, camera, 1, reach);
        if (water != null) {
            WaterFrame frame = water.frame();
            WaterSettings.Waves waves = water.waves();
            StateSlot.WATER_STATED.put(state, 1);
            StateSlot.WATER_EXTINCTION.put(state, frame.extinction());
            StateSlot.WATER_ALBEDO.put(state, frame.albedo());
            StateSlot.WATER_VOLUME_EXTINCTION.put(state, frame.volumeExtinction());
            StateSlot.WATER_REACH.put(state, reach);
            StateSlot.WAVES.put(state, waves.enabled() ? 1 : 0, waves.depth(), waves.frequency(),
                waves.frequencyScaling(), waves.mix(), waves.octaves(), waves.pull(), waves.shape(), waves.speed(),
                waves.speedScaling());
        }
        if (!VibrantVisuals.WATER.on() || !VibrantPack.shaderPackInUse()) return;

        BlockPos block = camera.blockPosition();
        WaterBiomes.around(level, camera.position().x, camera.position().z);
        int[] origin = WaterBiomes.origin();
        StateSlot.WATER_BIOMES_ORIGIN.put(state, origin[0] * WaterOptics.CELL, origin[1] * WaterOptics.CELL);
        WaterLight.around(level, block);
        BlockPos corner = WaterLight.corner();
        StateSlot.WATER_LIGHT_CORNER.put(state, corner.getX(), corner.getY(), corner.getZ());
        WaterFrame.Light light = light(level, camera, 1);
        StateSlot.WATER_PHASE_G.put(state, light.g());
        StateSlot.WATER_AMBIENT.put(state, light.ambient());
        FogDefinition.Medium fog = PlayerFog.shownWater(level, block);
        if (fog != null) StateSlot.WATER_FOG.put(state, fog.start(), fog.end());
    }
}
