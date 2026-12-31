package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.convert.ConvertedPack;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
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
 * collection's `directional_lights.flash`, or {@link LightingDefinition.Flash#JAVA} where it states none.
 * Java's flash raises the sky light factor by the flash's intensity, in the End's sky light colour, and
 * by a third of it under a boss's world fog. That raise stands for Mojang's own End flash, which states
 * {@link LightingDefinition.Flash#MOJANG_LUX} and throws a light peaking at that lux, and at a third of
 * it while the ender dragon is alive in the End, the same share Java keeps. So a flash of other lux
 * raises it in proportion, and the sky light's colour becomes its own and the flash's mixed by how much
 * of the sky light each gives.
 */
public final class EndFlash {
    /** Java's End biomes, which Bedrock's one End biome names `minecraft:end_lighting` for. */
    static final List<String> END = List.of("the_end", "end_highlands", "end_midlands",
        "end_barrens", "small_end_islands");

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
            return flashes.getOrDefault(named.getOrDefault(biome.getRegisteredName(), LightingDefinition.WHOLE_WORLD),
                LightingDefinition.Flash.JAVA);
        }
    }

    private EndFlash() {
    }

    /**
     * Lays the flash of the camera biome's lighting over a lightmap Java has already raised by its
     * own flash. While the Bedbug Vibrant pack lights the End with Bedrock's light, the flash is its
     * directional light (`VibrantPack`), so Java's raise is taken back off.
     *
     * @param javaRaise what Java added to the sky light factor for this flash
     */
    public static void light(LightmapRenderState state, ClientLevel level, Holder<Biome> biome, float javaRaise) {
        LightingDefinition.Flash flash = VibrantSettings.active().flashes().of(biome);
        if (javaRaise <= 0) return;

        if (level.dimension() == Level.END && VibrantPack.drawsBedrockLight()) {
            state.skyFactor -= javaRaise;
            return;
        }
        float sky = state.skyFactor - javaRaise;
        float thrown = javaRaise * flash.illuminance() / LightingDefinition.Flash.MOJANG_LUX;
        float total = sky + thrown;
        state.skyFactor = total;
        if (total <= 0) return;

        state.skyLightColor = new Vector3f(
            (state.skyLightColor.x() * sky + flash.red() / 255f * thrown) / total,
            (state.skyLightColor.y() * sky + flash.green() / 255f * thrown) / total,
            (state.skyLightColor.z() * sky + flash.blue() / 255f * thrown) / total);
    }
}
