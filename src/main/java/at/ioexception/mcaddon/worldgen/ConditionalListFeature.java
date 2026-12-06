package at.ioexception.mcaddon.worldgen;

import at.ioexception.mcaddon.bedrock.behaviour.Scatter;
import at.ioexception.mcaddon.bedrock.molang.MolangParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.List;
import java.util.Optional;

/**
 * Bedrock's `minecraft:conditional_list`: the features it lists, asked in order, each placed when
 * its Molang `condition` holds at the position given, and an entry with no condition always holds.
 *
 * Under `condition_success`, the default, the first entry whose condition holds is placed and ends
 * the list, and the feature succeeds because a condition held. Under `placement_success` the list
 * goes on past a placement that fails and ends at the first that succeeds.
 */
//? if >=26.3 {
/*public record ConditionalListFeature(List<Entry> entries, boolean untilPlaced)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record ConditionalListFeature(List<Entry> entries, boolean untilPlaced)
    implements BedrockFeatures.Config {
//?}
    public static final MapCodec<ConditionalListFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Entry.CODEC.listOf().fieldOf("entries").forGetter(ConditionalListFeature::entries),
            Codec.BOOL.optionalFieldOf("until_placed", false).forGetter(ConditionalListFeature::untilPlaced))
        .apply(instance, ConditionalListFeature::new));

    public MapCodec<ConditionalListFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        for (Entry entry : entries) {
            if (!entry.holds(level, origin)) continue;

            boolean placed = entry.feature().value().place(level, generator, random, origin);
            if (!untilPlaced || placed) return true;
        }
        return false;
    }

    public record Entry(Holder<PlacedFeature> feature, Optional<String> condition) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                PlacedFeature.CODEC.fieldOf("feature").forGetter(Entry::feature),
                Codec.STRING.optionalFieldOf("condition").forGetter(Entry::condition))
            .apply(instance, Entry::new));

        boolean holds(WorldGenLevel level, BlockPos origin) {
            return condition.map(source -> MolangParser.parse(source)
                .evaluate(Scatter.environment(level, origin)).number() != 0).orElse(true);
        }
    }
}
