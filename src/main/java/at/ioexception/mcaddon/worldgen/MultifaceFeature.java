package at.ioexception.mcaddon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.material.Fluids;

import java.util.List;
import java.util.Optional;

/**
 * Bedrock's `minecraft:multiface_feature`: its block placed at the position it is given, and then,
 * for as long as `chance_of_spreading` comes up, once more at a random spot within `search_range` of
 * that position, until a placement fails.
 *
 * A spot takes the block when it holds air or water and a face the feature allows touches a block
 * `can_place_on` lists, or any block with a solid face there when it lists none. A Java multiface
 * block, such as glow lichen, is given every allowed face it touches, because Java draws one with
 * no face as nothing.
 */
//? if >=26.3 {
/*public record MultifaceFeature(BlockState places, int searchRange, float chanceOfSpreading, boolean floor,
    boolean ceiling, boolean wall, Optional<List<SingleBlockFeature.StateMatch>> canPlaceOn)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record MultifaceFeature(BlockState places, int searchRange, float chanceOfSpreading, boolean floor,
    boolean ceiling, boolean wall, Optional<List<SingleBlockFeature.StateMatch>> canPlaceOn)
    implements BedrockFeatures.Config {
//?}
    public static final MapCodec<MultifaceFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            BlockState.CODEC.fieldOf("places").forGetter(MultifaceFeature::places),
            Codec.intRange(1, 64).optionalFieldOf("search_range", 1).forGetter(MultifaceFeature::searchRange),
            Codec.floatRange(0, 1).optionalFieldOf("chance_of_spreading", 0f)
                .forGetter(MultifaceFeature::chanceOfSpreading),
            Codec.BOOL.optionalFieldOf("floor", false).forGetter(MultifaceFeature::floor),
            Codec.BOOL.optionalFieldOf("ceiling", false).forGetter(MultifaceFeature::ceiling),
            Codec.BOOL.optionalFieldOf("wall", false).forGetter(MultifaceFeature::wall),
            SingleBlockFeature.StateMatch.CODEC.listOf().optionalFieldOf("can_place_on")
                .forGetter(MultifaceFeature::canPlaceOn))
        .apply(instance, MultifaceFeature::new));

    public MapCodec<MultifaceFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        if (!attach(level, origin)) return false;

        while (random.nextFloat() < chanceOfSpreading) {
            BlockPos spot = origin.offset(random.nextInt(2 * searchRange + 1) - searchRange,
                random.nextInt(2 * searchRange + 1) - searchRange, random.nextInt(2 * searchRange + 1) - searchRange);
            if (!attach(level, spot)) break;
        }
        return true;
    }

    private boolean attach(WorldGenLevel level, BlockPos at) {
        BlockState there = level.getBlockState(at);
        boolean water = there.getFluidState().is(Fluids.WATER) && there.getFluidState().isSource();
        if (!there.isAir() && !water) return false;

        List<Direction> faces = List.of(Direction.values()).stream()
            .filter(this::allows).filter(face -> touches(level, at, face)).toList();
        if (faces.isEmpty()) return false;

        BlockState state = places;
        if (state.getBlock() instanceof MultifaceBlock) {
            for (Direction face : faces) state = state.setValue(MultifaceBlock.getFaceProperty(face), true);
        }
        if (water && state.hasProperty(BlockStateProperties.WATERLOGGED)) {
            state = state.setValue(BlockStateProperties.WATERLOGGED, true);
        }
        return level.setBlock(at, state, Block.UPDATE_CLIENTS);
    }

    private boolean allows(Direction face) {
        return switch (face) {
            case DOWN -> floor;
            case UP -> ceiling;
            default -> wall;
        };
    }

    private boolean touches(WorldGenLevel level, BlockPos at, Direction face) {
        BlockPos against = at.relative(face);
        BlockState neighbour = level.getBlockState(against);
        return canPlaceOn.map(listed -> listed.stream().anyMatch(match -> match.matches(neighbour)))
            .orElseGet(() -> neighbour.isFaceSturdy(level, against, face.getOpposite()));
    }
}
