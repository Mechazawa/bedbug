package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.convert.ConvertedPack;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import org.joml.Vector3f;

import java.util.Collections;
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

    /** The flash of each lighting collection, and the collection each biome names. */
    public record Flashes(Map<String, LightingDefinition.Flash> flashes, Map<String, String> named) {
        static Flashes read(List<ConvertedPack> packs) {
            Map<String, LightingDefinition.Flash> flashes = new HashMap<>();
            Map<String, String> named = new HashMap<>();
            END.forEach(biome -> named.put("minecraft:" + biome, "minecraft:end_lighting"));
            for (ConvertedPack converted : packs) {
                flashes.putAll(LightingDefinition.flashes(converted.pack()));
                named.putAll(ClientBiomeDefinition.collectionsNamed(converted.pack(), converted.namespace(),
                    "lighting_identifier"));
            }
            return new Flashes(Collections.unmodifiableMap(flashes), Collections.unmodifiableMap(named));
        }

        LightingDefinition.Flash of(Holder<Biome> biome) {
            return flashes.get(named.getOrDefault(biome.getRegisteredName(), LightingDefinition.WHOLE_WORLD));
        }
    }

    private EndFlash() {
    }

    /**
     * Lays the flash of the camera biome's lighting over a lightmap Java has already raised by its
     * own flash.
     *
     * @param javaRaise what Java added to the sky light factor for this flash
     */
    public static void light(LightmapRenderState state, Holder<Biome> biome, float javaRaise) {
        LightingDefinition.Flash flash = VibrantSettings.active().flashes().of(biome);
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
