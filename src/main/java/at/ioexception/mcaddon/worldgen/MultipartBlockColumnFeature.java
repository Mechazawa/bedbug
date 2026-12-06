package at.ioexception.mcaddon.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;

import java.util.List;
import java.util.Optional;

/**
 * Bedrock's `minecraft:multipart_block_column_feature`: a column of up to four parts grown from the
 * position it is given. One block is the tip, two a frustum under the tip, three a base under
 * those, and a longer column pads the space between base and frustum with middle blocks.
 *
 * The column takes the spots that hold air or a block that may be replaced, counted from the origin
 * up to the height drawn, and stops at the first that does not, so a short column still ends in its
 * tip. `may_place_on` is asked of the block behind the origin.
 */
//? if >=26.3 {
/*public record MultipartBlockColumnFeature(BlockState tip, BlockState frustum, BlockState middle, BlockState base,
    List<GrowingPlantFeature.Height> heights, Direction direction,
    Optional<List<SingleBlockFeature.StateMatch>> mayPlaceOn)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record MultipartBlockColumnFeature(BlockState tip, BlockState frustum, BlockState middle, BlockState base,
    List<GrowingPlantFeature.Height> heights, Direction direction,
    Optional<List<SingleBlockFeature.StateMatch>> mayPlaceOn)
    implements BedrockFeatures.Config {
//?}
    public static final MapCodec<MultipartBlockColumnFeature> CODEC = RecordCodecBuilder.mapCodec(instance ->
        instance.group(
                BlockState.CODEC.fieldOf("tip").forGetter(MultipartBlockColumnFeature::tip),
                BlockState.CODEC.fieldOf("frustum").forGetter(MultipartBlockColumnFeature::frustum),
                BlockState.CODEC.fieldOf("middle").forGetter(MultipartBlockColumnFeature::middle),
                BlockState.CODEC.fieldOf("base").forGetter(MultipartBlockColumnFeature::base),
                GrowingPlantFeature.Height.CODEC.listOf().fieldOf("heights")
                    .forGetter(MultipartBlockColumnFeature::heights),
                Direction.CODEC.fieldOf("direction").forGetter(MultipartBlockColumnFeature::direction),
                SingleBlockFeature.StateMatch.CODEC.listOf().optionalFieldOf("may_place_on")
                    .forGetter(MultipartBlockColumnFeature::mayPlaceOn))
            .apply(instance, MultipartBlockColumnFeature::new));

    public MapCodec<MultipartBlockColumnFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        BlockState behind = level.getBlockState(origin.relative(direction.getOpposite()));
        if (mayPlaceOn.isPresent() && mayPlaceOn.get().stream().noneMatch(match -> match.matches(behind))) {
            return false;
        }
        GrowingPlantFeature.Height drawn = GrowingPlantFeature.Height.pick(heights, random);
        if (drawn == null) return false;

        int wanted = drawn.draw(random);
        int length = 0;
        while (length < wanted && level.getBlockState(origin.relative(direction, length)).canBeReplaced()) length++;
        if (length == 0) return false;

        for (int index = 0; index < length; index++) {
            level.setBlock(origin.relative(direction, index), part(index, length), Block.UPDATE_CLIENTS);
        }
        return true;
    }

    private BlockState part(int index, int length) {
        if (index == length - 1) return tip;
        if (index == length - 2) return frustum;
        return index == 0 ? base : middle;
    }
}
