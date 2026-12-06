package at.ioexception.mcaddon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;

/**
 * Bedrock's `minecraft:partially_exposed_blob_feature`: its block put in place of solid blocks in a
 * cube of `placement_radius_around_floor` round the position it is given, each at the chance it
 * states, where every neighbour of the block but the one past `exposed_face` is solid too.
 *
 * It is the shape of Java's underwater magma without the floor search: a block of the blob is
 * embedded in its surface on every side but the exposed one.
 */
//? if >=26.3 {
/*public record PartiallyExposedBlobFeature(BlockState places, int radius, float probability, Direction exposedFace)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record PartiallyExposedBlobFeature(BlockState places, int radius, float probability, Direction exposedFace)
    implements BedrockFeatures.Config {
//?}
    public static final MapCodec<PartiallyExposedBlobFeature> CODEC = RecordCodecBuilder.mapCodec(instance ->
        instance.group(
                BlockState.CODEC.fieldOf("places").forGetter(PartiallyExposedBlobFeature::places),
                Codec.intRange(0, 8).optionalFieldOf("radius", 0).forGetter(PartiallyExposedBlobFeature::radius),
                Codec.floatRange(0, 1).optionalFieldOf("probability", 1f)
                    .forGetter(PartiallyExposedBlobFeature::probability),
                Direction.CODEC.optionalFieldOf("exposed_face", Direction.UP)
                    .forGetter(PartiallyExposedBlobFeature::exposedFace))
            .apply(instance, PartiallyExposedBlobFeature::new));

    public MapCodec<PartiallyExposedBlobFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        boolean placed = false;
        for (BlockPos at : BlockPos.betweenClosed(origin.offset(-radius, -radius, -radius),
            origin.offset(radius, radius, radius))) {
            if (!embedded(level, at) || random.nextFloat() >= probability) continue;
            placed |= level.setBlock(at, places, Block.UPDATE_CLIENTS);
        }
        return placed;
    }

    private boolean embedded(WorldGenLevel level, BlockPos at) {
        if (!solid(level, at)) return false;
        for (Direction face : Direction.values()) {
            if (face != exposedFace && !solid(level, at.relative(face))) return false;
        }
        return true;
    }

    private static boolean solid(WorldGenLevel level, BlockPos at) {
        BlockState state = level.getBlockState(at);
        return !state.isAir() && state.getFluidState().isEmpty();
    }
}
