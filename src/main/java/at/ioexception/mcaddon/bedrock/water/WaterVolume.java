package at.ioexception.mcaddon.bedrock.water;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The water medium of a fog file's `volumetric` block: how dense the water is and what each unit of
 * that density scatters and absorbs, per channel.
 *
 * Mojang's volumetric fog page gives `max_density` with `uniform` for water and the two coefficient
 * triples, and says Bedrock's volumes reduce the absorption to its luminance. The coefficients are
 * per block at a density of one, so the medium's coefficients are the density times the stated ones.
 * A fog stating coefficients and no density is read at a density of one, since nothing is published
 * for it. Only the fog's water half is read here; the air half belongs to the volumetric fog pass.
 *
 * @param henyeyGreensteinG the phase function's asymmetry, which the water pass does not draw
 */
public record WaterVolume(float density, float[] scattering, float[] absorption, Float henyeyGreensteinG) {

    /** Every fog file's water medium, by the fog's identifier. A fog stating none is left out. */
    public static Map<String, WaterVolume> readAll(BedrockPack pack) {
        Map<String, WaterVolume> found = new LinkedHashMap<>();
        for (Path file : pack.list("fogs", ".json")) {
            try {
                JsonObject settings = Json.parseObject(file).getAsJsonObject("minecraft:fog_settings");
                JsonObject description = settings == null ? null : settings.getAsJsonObject("description");
                String identifier = description == null ? null : Json.text(description, "identifier", null);
                WaterVolume volume = settings == null ? null : tryFrom(settings.getAsJsonObject("volumetric"));
                if (identifier != null && volume != null) found.put(identifier, volume);
            } catch (IOException | RuntimeException error) {
                McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
            }
        }
        return found;
    }

    /** Names what a pack's water media state that the water pass does not draw. */
    public static void report(BedrockPack pack) {
        readAll(pack).values().stream().filter(volume -> volume.henyeyGreensteinG != null).findAny()
            .ifPresent(volume -> AddonEntities.unsupported("fog volumetric henyey_greenstein_g water"));
    }

    static WaterVolume tryFrom(JsonObject volumetric) {
        JsonObject coefficients = child(child(volumetric, "media_coefficients"), "water");
        if (coefficients == null) return null;

        JsonObject density = child(child(volumetric, "density"), "water");
        JsonObject phase = child(child(volumetric, "henyey_greenstein_g"), "water");
        return new WaterVolume(density == null ? 1f : (float) Json.number(density, "max_density", 1),
            triple(coefficients.get("scattering")), triple(coefficients.get("absorption")),
            phase == null || !phase.has("henyey_greenstein_g") ? null
                : (float) Json.number(phase, "henyey_greenstein_g", 0));
    }

    /** The medium as coefficients per block, its absorption reduced to one channel as Bedrock's volumes do. */
    public WaterOptics optics() {
        float absorbed = density * WaterOptics.luminance(absorption);
        float[] scatter = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            scatter[channel] = density * scattering[channel];
        }
        return WaterOptics.of(new float[] {absorbed, absorbed, absorbed}, scatter);
    }

    private static JsonObject child(JsonObject parent, String key) {
        return parent != null && parent.has(key) && parent.get(key).isJsonObject() ? parent.getAsJsonObject(key) : null;
    }

    private static float[] triple(JsonElement value) {
        if (value == null) return new float[3];
        if (value.isJsonPrimitive()) {
            float single = value.getAsFloat();
            return new float[] {single, single, single};
        }
        if (!value.isJsonArray()) return new float[3];

        JsonArray channels = value.getAsJsonArray();
        float[] read = new float[3];
        for (int i = 0; i < Math.min(3, channels.size()); i++) read[i] = channels.get(i).getAsFloat();
        return read;
    }
}
