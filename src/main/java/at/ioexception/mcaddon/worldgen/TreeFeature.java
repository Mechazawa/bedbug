package at.ioexception.mcaddon.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.List;
import java.util.Optional;

/**
 * Bedrock's `minecraft:tree_feature`: a Java tree, grown only on a block the pack's `may_grow_on`
 * names. Java's tree feature asks nothing about the ground it stands on.
 */
//? if >=26.3 {
/*public record TreeFeature(Holder<PlacedFeature> tree, Optional<List<SingleBlockFeature.StateMatch>> mayGrowOn)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record TreeFeature(Holder<PlacedFeature> tree, Optional<List<SingleBlockFeature.StateMatch>> mayGrowOn)
    implements BedrockFeatures.Config {
//?}
    public static final MapCodec<TreeFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            PlacedFeature.CODEC.fieldOf("tree").forGetter(TreeFeature::tree),
            SingleBlockFeature.StateMatch.CODEC.listOf().optionalFieldOf("may_grow_on")
                .forGetter(TreeFeature::mayGrowOn))
        .apply(instance, TreeFeature::new));

    public MapCodec<TreeFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        BlockState ground = level.getBlockState(origin.below());
        if (mayGrowOn.isPresent() && mayGrowOn.get().stream().noneMatch(match -> match.matches(ground))) {
            return false;
        }
        return tree.value().place(level, generator, random, origin);
    }
}
