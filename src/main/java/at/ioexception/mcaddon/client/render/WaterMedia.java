package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.water.WaterFrame;
import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import at.ioexception.mcaddon.bedrock.water.WaterSettings;
import at.ioexception.mcaddon.bedrock.water.WaterVolume;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.convert.Names;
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

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Which water each biome holds, and the water a frame is seen through when the camera is in it.
 *
 * A biome takes the `water/` collection its client biome names through `minecraft:water_identifier`,
 * and else the one in a pack's `water/water.json`. Every one of Bedrock's own biomes names
 * `minecraft:default_water`, so a pack defining that identifier in any file sets the water of the
 * game's own biomes. The fog a biome names may state a water medium in its `volumetric` block.
 *
 * Where both are stated, the water file decides how the water dims what is seen through it, which
 * is the per channel extinction no fog volume can carry, and the fog's medium decides the light the
 * water scatters, which is what a volume is. Either alone decides both.
 *
 * The water is the camera biome's, unblended. The light it scatters is white, as bright as Java's
 * light at the camera: the brighter of the block light and the sky light times the sky's own
 * brightness, each over fifteen.
 */
public final class WaterMedia {
    /** Bedrock's naming of the water every one of its own biomes holds. */
    static final String VANILLA = "minecraft:default_water";

    /** One biome's water and how much of its water colour tints it. */
    record Body(WaterOptics optics, float contribution) {
        static Body of(WaterSettings settings, WaterVolume volume) {
            if (settings == null && volume == null) return null;
            if (settings == null) return new Body(volume.optics(), 0);

            WaterOptics optics = volume == null ? settings.optics() : settings.optics().scatteringAs(volume.optics());
            return new Body(optics, settings.contribution());
        }
    }

    private static final Map<String, Body> BY_BIOME = new HashMap<>();
    private static final Map<Holder<Biome>, Body> BY_HOLDER = new IdentityHashMap<>();
    private static Body unnamed;
    private static Body vanilla;
    private static WaterFrame current;

    private WaterMedia() {
    }

    public static void load() {
        Map<String, WaterSettings> settings = new HashMap<>();
        Map<String, WaterVolume> volumes = new HashMap<>();
        Map<String, String> named = new HashMap<>();
        Map<String, String> fogs = new HashMap<>();
        String wholeWorld = null;

        for (ConvertedPack converted : ActiveAddons.active().converted()) {
            settings.putAll(WaterSettings.readAll(converted.pack()));
            volumes.putAll(WaterVolume.readAll(converted.pack()));
            String packWide = WaterSettings.wholeWorld(converted.pack());
            if (packWide != null) wholeWorld = packWide;
            named.putAll(ClientBiomeDefinition.collectionsNamed(converted.pack(), converted.namespace(),
                "water_identifier"));
            ClientBiomeDefinition.fogNames(converted.pack()).forEach((biome, fog) -> {
                Names.Identifier id = Names.split(biome, "minecraft");
                fogs.put(id.namespace() + ":" + id.path(), fog);
            });
        }

        BY_BIOME.clear();
        BY_HOLDER.clear();
        WaterSettings whole = wholeWorld == null ? null : settings.get(wholeWorld);
        unnamed = Body.of(whole, null);
        vanilla = Body.of(settings.getOrDefault(VANILLA, whole), null);
        Set<String> biomes = new HashSet<>(named.keySet());
        biomes.addAll(fogs.keySet());
        for (String biome : biomes) {
            WaterSettings water = named.containsKey(biome) ? settings.get(named.get(biome)) : null;
            if (water == null) water = biome.startsWith("minecraft:") ? settings.getOrDefault(VANILLA, whole) : whole;
            BY_BIOME.put(biome, Body.of(water, volumes.get(fogs.get(biome))));
        }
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

    /**
     * Works out the water a frame from this camera is seen through: null unless the option is on,
     * the camera is under water and a pack states the water of the biome it is in.
     *
     * @param reach the farthest distance the frame shows, in blocks
     */
    public static WaterFrame at(ClientLevel level, Camera camera, float partialTick, float reach) {
        current = null;
        if (!VibrantVisuals.WATER.on()) return null;
        //? if >=26.4 {
        /*if (camera.getFogType() != FogType.WATER) return null;
        *///?} else {
        if (camera.getFluidInCamera() != FogType.WATER) return null;
        //?}

        BlockPos at = camera.blockPosition();
        Holder<Biome> biome = level.getBiome(at);
        Body body = of(biome);
        if (body == null) return null;

        float sky = level.getBrightness(LightLayer.SKY, at)
            * camera.attributeProbe().getValue(EnvironmentAttributes.SKY_LIGHT_FACTOR, partialTick);
        float light = Math.max(level.getBrightness(LightLayer.BLOCK, at), sky) / 15f;
        int colour = biome.value().getWaterColor();
        float[] dye = {linear(colour >> 16), linear(colour >> 8), linear(colour)};
        current = body.optics().lit(light, dye, body.contribution(), reach);
        return current;
    }

    private static float linear(int channel) {
        float value = (channel & 0xFF) / 255f;
        return value <= 0.04045f ? value / 12.92f : (float) Math.pow((value + 0.055) / 1.055, 2.4);
    }
}
