package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.registry.ActiveAddons;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The light Bedrock's End flash throws, laid over the one Java's flash throws.
 *
 * A biome takes the lighting collection its client biome names, Bedrock's own End taking
 * `minecraft:end_lighting` and any other biome `minecraft:default_lighting`, and the flash is that
 * collection's `directional_lights.flash`. Java's flash raises the sky light by the flash's intensity
 * in white. That raise stands for the 3 lux Mojang's own End flash states, so a flash of other lux
 * raises it in proportion, and the sky light's colour becomes its own and the flash's mixed by how
 * much of the sky light each gives.
 */
public final class EndFlash {
    /** Java's End biomes, which Bedrock's one End biome names `minecraft:end_lighting` for. */
    private static final List<String> END = List.of("the_end", "end_highlands", "end_midlands",
        "end_barrens", "small_end_islands");

    /** The lux of Mojang's own End flash, which Java's flash is taken to throw. */
    static final float JAVA_FLASH_LUX = 3f;

    private static final Map<String, LightingDefinition.Flash> FLASHES = new HashMap<>();
    private static final Map<String, String> NAMED = new HashMap<>();

    private EndFlash() {
    }

    public static void load() {
        FLASHES.clear();
        NAMED.clear();
        END.forEach(biome -> NAMED.put("minecraft:" + biome, "minecraft:end_lighting"));

        for (ConvertedPack converted : ActiveAddons.active().converted()) {
            FLASHES.putAll(LightingDefinition.flashes(converted.pack()));
            NAMED.putAll(ClientBiomeDefinition.collectionsNamed(converted.pack(), converted.namespace(),
                "lighting_identifier"));
        }
    }

    /**
     * Lays the flash of the camera biome's lighting over a lightmap Java has already raised by its
     * own flash.
     *
     * @param javaRaise what Java added to the sky light factor for this flash
     */
    public static void light(LightmapRenderState state, Holder<Biome> biome, float javaRaise) {
        LightingDefinition.Flash flash = FLASHES.get(
            NAMED.getOrDefault(biome.getRegisteredName(), LightingDefinition.WHOLE_WORLD));
        if (flash == null || javaRaise <= 0) return;

        float sky = state.skyFactor - javaRaise;
        float thrown = javaRaise * flash.illuminance() / JAVA_FLASH_LUX;
        float total = sky + thrown;
        state.skyFactor = total;
        if (total <= 0) return;

        state.skyLightColor = new Vector3f(
            (state.skyLightColor.x() * sky + flash.red() / 255f * thrown) / total,
            (state.skyLightColor.y() * sky + flash.green() / 255f * thrown) / total,
            (state.skyLightColor.z() * sky + flash.blue() / 255f * thrown) / total);
    }
}
