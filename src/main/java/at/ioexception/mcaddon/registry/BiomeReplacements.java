package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.bedrock.behaviour.BiomeReplacement;
import at.ioexception.mcaddon.mixin.HolderReferenceAccessor;
import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The pack biomes one multi-noise biome source puts in place of the vanilla biomes it lists, which
 * is how `minecraft:replace_biomes` places a pack's biome in Bedrock's overworld and nether.
 *
 * Java picks a biome from the climate first, and a replacement then takes its share of that biome
 * column by column, so the land keeps the shape the vanilla biome gave it. Where two replacements of
 * one biome both take a column, the lower roll wins, which is the Bedrock wiki's rule.
 *
 * A replacement is resolved through the registry its target came from. An add-on outside the active
 * set offers no data pack, so its biome is missing there and it replaces nothing.
 */
public final class BiomeReplacements {
    private static final BiomeReplacements NONE = new BiomeReplacements(Map.of());

    /** Every add-on's replacements, by the vanilla biome they take from. */
    private static final Map<ResourceKey<Biome>, List<Declared>> DECLARED = new HashMap<>();

    private final Map<Holder<Biome>, List<Swap>> byTarget;

    private BiomeReplacements(Map<Holder<Biome>, List<Swap>> byTarget) {
        this.byTarget = byTarget;
    }

    /**
     * Records one pack biome's replacements. The salt is the biome and the entry's place in its list,
     * so two entries roll apart and, as Mojang warns, inserting an entry ahead of others moves them.
     */
    static void declare(ResourceKey<Biome> biome, List<BiomeReplacement> rules) {
        for (int index = 0; index < rules.size(); index++) {
            BiomeReplacement rule = rules.get(index);
            long salt = biome.identifier().toString().hashCode() * 31L + index;
            rule.targets().forEach(target -> DECLARED.computeIfAbsent(
                ResourceKey.create(Registries.BIOME, Platform.id("minecraft", target)), key -> new ArrayList<>())
                .add(new Declared(biome, rule, salt)));
        }
    }

    /** The replacements of the biomes a source lists, for the pack biomes its registry holds. */
    public static BiomeReplacements of(Stream<Holder<Biome>> listed) {
        if (DECLARED.isEmpty()) return NONE;

        Map<Holder<Biome>, List<Swap>> byTarget = new HashMap<>();
        listed.distinct().forEach(target -> target.unwrapKey().map(DECLARED::get).ifPresent(declared -> {
            List<Swap> swaps = declared.stream()
                .flatMap(one -> resolve(target, one.biome())
                    .map(biome -> new Swap(biome, one.rule(), one.salt())).stream())
                .toList();
            if (!swaps.isEmpty()) byTarget.put(target, swaps);
        }));
        return byTarget.isEmpty() ? NONE : new BiomeReplacements(byTarget);
    }

    @SuppressWarnings("unchecked")
    private static Optional<Holder<Biome>> resolve(Holder<Biome> target, ResourceKey<Biome> biome) {
        if (!(target instanceof Holder.Reference<Biome> reference)) return Optional.empty();
        if (!(((HolderReferenceAccessor<Biome>) reference).mcaddon$owner() instanceof HolderGetter<?> getter)) {
            return Optional.empty();
        }
        return ((HolderGetter<Biome>) getter).get(biome).map(found -> found);
    }

    public Stream<Holder<Biome>> added() {
        return byTarget.values().stream().flatMap(List::stream).map(Swap::biome).distinct();
    }

    /** The biome at a column of quarts, given the one the climate chose there. */
    public Holder<Biome> at(Holder<Biome> chosen, int quartX, int quartZ, long seed) {
        List<Swap> swaps = byTarget.get(chosen);
        if (swaps == null) return chosen;

        int blockX = QuartPos.toBlock(quartX);
        int blockZ = QuartPos.toBlock(quartZ);
        Holder<Biome> winner = chosen;
        double lowest = Double.MAX_VALUE;
        for (Swap swap : swaps) {
            double roll = swap.rule().roll(seed + swap.salt(), blockX, blockZ);
            if (swap.rule().takes(roll) && roll < lowest) {
                lowest = roll;
                winner = swap.biome();
            }
        }
        return winner;
    }

    private record Declared(ResourceKey<Biome> biome, BiomeReplacement rule, long salt) {
    }

    private record Swap(Holder<Biome> biome, BiomeReplacement rule, long salt) {
    }
}
