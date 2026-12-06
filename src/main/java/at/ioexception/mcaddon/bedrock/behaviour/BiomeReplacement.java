package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.convert.BedrockBiomeNames;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Set;

/**
 * One entry of a biome's `minecraft:replace_biomes`: the vanilla biomes it takes a share of, in one
 * dimension, in patches.
 *
 * Mojang publishes the fields and not the noise. Here the world is cut into cells of
 * `PATCH_BLOCKS / noise_frequency_scale` blocks, each holding one jittered point and one roll
 * between 0 and 1, and a position takes the roll of its nearest point. A position whose roll is
 * under `amount` is replaced, so `amount` is the share of the target's area that is replaced and
 * the frequency scale sets how large each patch is.
 *
 * @param targets the Java ids of the biomes taken from, as paths in the `minecraft` namespace
 */
public record BiomeReplacement(List<String> targets, float amount, float frequencyScale) {
    /** The width in blocks of a patch at a frequency scale of 1, about as wide as one of Java's biomes. */
    public static final double PATCH_BLOCKS = 256;

    /** Bedrock's nether biomes, the only targets a nether replacement takes and none an overworld one takes. */
    private static final Set<String> NETHER_BIOMES =
        Set.of("hell", "crimson_forest", "warped_forest", "soulsand_valley", "basalt_deltas");

    /**
     * Reads one entry, or null when it names no dimension Bedrock allows, an amount or a scale out of
     * Mojang's range, or no target in its dimension.
     */
    public static BiomeReplacement read(JsonElement json) {
        if (json == null || !json.isJsonObject()) return null;
        JsonObject entry = json.getAsJsonObject();

        String dimension = Json.text(entry, "dimension", "");
        boolean nether = dimension.equals("minecraft:nether");
        if (!nether && !dimension.equals("minecraft:overworld")) return null;

        float amount = (float) Json.number(entry, "amount", 0);
        float scale = (float) Json.number(entry, "noise_frequency_scale", 0);
        if (amount <= 0 || amount > 1 || scale <= 0 || scale > 100) return null;

        List<String> targets = Json.list(entry, "targets").stream()
            .filter(JsonElement::isJsonPrimitive)
            .map(JsonElement::getAsString)
            .map(name -> name.substring(name.indexOf(':') + 1))
            .filter(name -> NETHER_BIOMES.contains(name) == nether)
            .map(BedrockBiomeNames::toJava)
            .distinct()
            .toList();
        return targets.isEmpty() ? null : new BiomeReplacement(targets, amount, scale);
    }

    /** The roll at a block column for one world seed, between 0 and 1. */
    public double roll(long seed, int blockX, int blockZ) {
        double size = PATCH_BLOCKS / frequencyScale;
        double x = blockX / size;
        double z = blockZ / size;
        int cellX = (int) Math.floor(x);
        int cellZ = (int) Math.floor(z);

        double nearest = Double.MAX_VALUE;
        double roll = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long hash = mix(seed + mix(cellX + dx) * 31 + (cellZ + dz));
                long second = mix(hash);
                double pointX = cellX + dx + unit(hash) - x;
                double pointZ = cellZ + dz + unit(second) - z;
                double distance = pointX * pointX + pointZ * pointZ;
                if (distance < nearest) {
                    nearest = distance;
                    roll = unit(mix(second));
                }
            }
        }
        return roll;
    }

    public boolean takes(double roll) {
        return roll < amount;
    }

    private static long mix(long value) {
        long mixed = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        mixed = (mixed ^ (mixed >>> 27)) * 0x94d049bb133111ebL;
        return mixed ^ (mixed >>> 31);
    }

    private static double unit(long hash) {
        return (hash >>> 11) * 0x1.0p-53;
    }
}
