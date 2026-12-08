package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.water.WaterFrame;
import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import at.ioexception.mcaddon.bedrock.water.WaterSettings;
import at.ioexception.mcaddon.bedrock.fog.Volumetric;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.material.FogType;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Which water each biome holds, and the water a frame is seen through when the camera is in it.
 *
 * A biome takes the `water/` collection its client biome names through `minecraft:water_identifier`,
 * and else the one in a pack's `water/water.json`. Every one of Bedrock's own biomes names
 * `minecraft:default_water`, so a pack defining that identifier in any file sets the water of the
 * game's own biomes. The fog in force, pushed or the biome's (`PlayerFog.volumetric`), may state a
 * water medium in its `volumetric` block.
 *
 * Where both are stated, the water file decides how the water dims what is seen through it, which
 * is the per channel extinction no fog volume can carry, and the fog's medium decides the light the
 * water scatters, which is what a volume is. Either alone decides both.
 *
 * The water around a place is blended across the biomes beside it (`WaterOptics.around`), as
 * Bedrock blends water by where it lies. The light it scatters is white, as bright as Java's
 * light at the camera: the brighter of the block light and the sky light times the sky's own
 * brightness, each over fifteen, the sky light taken above the camera's run of water
 * (`UnderwaterLight.sky`).
 */
public final class WaterMedia {
    /** Bedrock's naming of the water every one of its own biomes holds. */
    static final String VANILLA = "minecraft:default_water";

    /** One biome's water, how much of its water colour tints it, and its surface. */
    record Body(WaterOptics optics, float contribution, WaterSettings.Waves waves) {
        Body with(Volumetric.Volume volume) {
            return volume == null ? this : new Body(optics.scatteringAs(WaterOptics.of(volume)), contribution, waves);
        }

        static Body of(WaterSettings settings) {
            return settings == null ? null : new Body(settings.optics(), settings.contribution(), settings.waves());
        }
    }

    /** The water around the camera as the Bedbug Vibrant shader pack draws it. */
    public record Seen(WaterFrame frame, WaterSettings.Waves waves) {
    }

    /**
     * What a frame seen from the air shows the water under a surface lit by: the light at the camera,
     * and the reach.
     */
    public record Above(float light, float reach) {
        /** The water at a place across the world as `WaterBiomes` last held it, or null for none. */
        public WaterFrame at(double x, double z) {
            WaterOptics optics = WaterBiomes.at(x, z);
            return optics == null ? null : optics.lit(light, reach);
        }
    }

    /**
     * The caustics every water draws and the image of their texture, or null where the pack names
     * none. Bedrock reads caustics for the whole world, not per biome, so they are those of the water
     * every unnamed biome takes, else of `minecraft:default_water`.
     */
    public record Caustics(WaterSettings.Caustics settings, Path image) {
    }

    private static final Map<String, Body> BY_BIOME = new HashMap<>();
    private static final Map<Holder<Biome>, Body> BY_HOLDER = new IdentityHashMap<>();
    private static Body unnamed;
    private static Body vanilla;
    private static Caustics caustics = new Caustics(WaterSettings.Caustics.DEFAULT, null);
    private static WaterFrame current;
    private static Above fromAbove;

    private WaterMedia() {
    }

    public static void load() {
        Map<String, WaterSettings> settings = new HashMap<>();
        Map<String, ConvertedPack> from = new HashMap<>();
        Map<String, String> named = new HashMap<>();
        String wholeWorld = null;

        for (ConvertedPack converted : ActiveAddons.active().converted()) {
            Map<String, WaterSettings> own = WaterSettings.readAll(converted.pack());
            settings.putAll(own);
            own.keySet().forEach(identifier -> from.put(identifier, converted));
            String packWide = WaterSettings.wholeWorld(converted.pack());
            if (packWide != null) wholeWorld = packWide;
            named.putAll(ClientBiomeDefinition.collectionsNamed(converted.pack(), converted.namespace(),
                "water_identifier"));
        }

        BY_BIOME.clear();
        BY_HOLDER.clear();
        WaterSettings whole = wholeWorld == null ? null : settings.get(wholeWorld);
        unnamed = Body.of(whole);
        WaterSettings ownDefault = settings.getOrDefault(VANILLA, whole);
        named.forEach((biome, collection) -> BY_BIOME.put(biome, Body.of(settings.containsKey(collection)
            ? settings.get(collection) : biome.startsWith("minecraft:") ? ownDefault : whole)));
        vanilla = Body.of(ownDefault);

        WaterSettings global = whole != null ? whole : ownDefault;
        WaterSettings.Caustics stated = global == null ? WaterSettings.Caustics.DEFAULT : global.caustics();
        caustics = new Caustics(stated, stated.texture() == null ? null
            : from.get(global.identifier()).textureFile(stated.texture()));
    }

    public static Caustics caustics() {
        return caustics;
    }

    /** The water one biome holds, or null where no pack states any. */
    static Body of(Holder<Biome> biome) {
        return BY_HOLDER.computeIfAbsent(biome, holder -> holder.unwrapKey()
            .map(key -> {
                String name = Platform.idOf(key).toString();
                if (BY_BIOME.containsKey(name)) return BY_BIOME.get(name);
                return name.startsWith("minecraft:") ? vanilla : unnamed;
            })
            .orElse(unnamed));
    }

    /** The water the last frame was seen through, or null for none. */
    public static WaterFrame current() {
        return current;
    }

    /** How the last frame seen from the air lit the water under its surfaces, or null for none. */
    public static Above fromAbove() {
        return fromAbove;
    }

    /**
     * Works out the water around the camera (`around`), which is what the camera sees through while
     * it is under water: null unless the option is on, no shader pack draws the world, the camera is
     * in water and a pack states the water of a biome around it. With the camera in air it keeps how
     * the water under a surface is lit, by the light at the camera; each surface takes the water of
     * its own place (`WaterBiomes`).
     *
     * @param reach the farthest distance the frame shows, in blocks
     * @return the water the camera is in, or null
     */
    public static WaterFrame at(ClientLevel level, Camera camera, float partialTick, float reach) {
        current = null;
        fromAbove = null;
        if (!VibrantVisuals.WATER.on() || VibrantPack.shaderPackInUse()) return null;
        //? if >=26.4 {
        /*FogType medium = camera.getFogType();
        *///?} else {
        FogType medium = camera.getFluidInCamera();
        //?}
        if (medium != FogType.WATER && medium != FogType.NONE) return null;

        if (medium == FogType.NONE) {
            fromAbove = new Above(light(level, camera, partialTick), reach);
            return null;
        }
        Seen seen = around(level, camera, partialTick, reach);
        current = seen == null ? null : seen.frame();
        return current;
    }

    /**
     * The water around the camera, lit by the light at the camera, whether or not the camera is in
     * it; null where no pack states any. The water is blended across the cells around the camera
     * (`WaterOptics.around`), each cell's biome taken at the camera's height. The waves are the
     * camera biome's.
     */
    public static Seen around(ClientLevel level, Camera camera, float partialTick, float reach) {
        BlockPos at = camera.blockPosition();
        int quartY = at.getY() >> 2;
        WaterOptics optics = WaterOptics.around(camera.position().x, camera.position().z,
            (quartX, quartZ) -> optics(ColourGrading.biomeOf(level, quartX, quartY, quartZ)));
        if (optics == null) return null;

        Body own = of(level.getBiome(at));
        return new Seen(optics.lit(light(level, camera, partialTick), reach),
            own == null ? WaterSettings.Waves.DEFAULT : own.waves());
    }

    /** The brightness of the light water scatters, from nothing to full: the light at the camera. */
    public static float light(ClientLevel level, Camera camera, float partialTick) {
        BlockPos at = camera.blockPosition();
        float sky = UnderwaterLight.sky(level, at)
            * camera.attributeProbe().getValue(EnvironmentAttributes.SKY_LIGHT_FACTOR, partialTick);
        return Math.max(level.getBrightness(LightLayer.BLOCK, at), sky) / 15f;
    }

    /**
     * The water one biome holds as the passes read it: its own, or a fog's water medium (pushed, else
     * the biome fog's), with its albedo dyed by the biome's water colour. Null where neither is stated.
     */
    static WaterOptics optics(Holder<Biome> biome) {
        Volumetric.Volume volume = PlayerFog.volumetric(biome, "water");
        Body body = of(biome);
        if (body == null && volume == null) return null;
        body = body == null ? new Body(WaterOptics.of(volume), 0, WaterSettings.Waves.DEFAULT) : body.with(volume);
        int colour = biome.value().getWaterColor();
        return body.optics().dyed(new float[] {linear(colour >> 16), linear(colour >> 8), linear(colour)},
            body.contribution());
    }

    private static float linear(int channel) {
        float value = (channel & 0xFF) / 255f;
        return value <= 0.04045f ? value / 12.92f : (float) Math.pow((value + 0.055) / 1.055, 2.4);
    }
}
