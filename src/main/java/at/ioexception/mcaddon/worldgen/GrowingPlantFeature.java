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
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Bedrock's `minecraft:growing_plant_feature`: a column of body blocks with a head block at its tip,
 * grown up or down from the position it is given, each block picked by weight on its own.
 *
 * The height is drawn from the weighted list and counted from the origin. Blocks in the way before
 * the first air are skipped and still count, the column ends at the first block that is not air,
 * and the last block placed is always a head. With `allow_water` the first spot may be water, and a
 * water spot with no air above it holds the head alone.
 */
//? if >=26.3 {
/*public record GrowingPlantFeature(List<SingleBlockFeature.Choice> body, List<SingleBlockFeature.Choice> head,
    List<Height> heights, Direction direction, boolean allowWater, Optional<Height> age)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record GrowingPlantFeature(List<SingleBlockFeature.Choice> body, List<SingleBlockFeature.Choice> head,
    List<Height> heights, Direction direction, boolean allowWater, Optional<Height> age)
    implements BedrockFeatures.Config {
//?}
    public static final MapCodec<GrowingPlantFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            SingleBlockFeature.Choice.CODEC.listOf().fieldOf("body").forGetter(GrowingPlantFeature::body),
            SingleBlockFeature.Choice.CODEC.listOf().fieldOf("head").forGetter(GrowingPlantFeature::head),
            Height.CODEC.listOf().fieldOf("heights").forGetter(GrowingPlantFeature::heights),
            Direction.CODEC.fieldOf("direction").forGetter(GrowingPlantFeature::direction),
            Codec.BOOL.optionalFieldOf("allow_water", false).forGetter(GrowingPlantFeature::allowWater),
            Height.CODEC.optionalFieldOf("age").forGetter(GrowingPlantFeature::age))
        .apply(instance, GrowingPlantFeature::new));

    public MapCodec<GrowingPlantFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        Height drawn = Height.pick(heights, random);
        if (drawn == null) return false;
        int height = drawn.draw(random);

        List<BlockPos> column = new ArrayList<>();
        boolean headOnly = false;
        for (int step = 0; step < height && !headOnly; step++) {
            BlockPos at = origin.relative(direction, step);
            BlockState there = level.getBlockState(at);
            if (column.isEmpty()) {
                boolean water = allowWater && there.getFluidState().is(Fluids.WATER)
                    && there.getFluidState().isSource();
                if (!there.isAir() && !water) continue;
                headOnly = water && !level.getBlockState(at.above()).isAir();
            } else if (!there.isAir()) {
                break;
            }
            column.add(at);
        }
        if (column.isEmpty()) return false;

        for (int index = 0; index < column.size(); index++) {
            boolean tip = index == column.size() - 1;
            BlockState state = SingleBlockFeature.Choice.pick(tip ? head : body, random);
            if (state == null) continue;
            if (tip && age.isPresent()) state = aged(state, age.get().draw(random));
            level.setBlock(column.get(index), state, Block.UPDATE_CLIENTS);
        }
        return true;
    }

    private static BlockState aged(BlockState state, int value) {
        Property<?> property = state.getBlock().getStateDefinition().getProperty("age");
        if (property instanceof IntegerProperty integer && integer.getPossibleValues().contains(value)) {
            return state.setValue(integer, value);
        }
        return state;
    }

    /** A height or an inclusive range of heights, with the weight it is drawn by. */
    public record Height(int min, int max, int weight) {
        static final Codec<Height> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("min").forGetter(Height::min),
                Codec.INT.fieldOf("max").forGetter(Height::max),
                Codec.INT.optionalFieldOf("weight", 1).forGetter(Height::weight))
            .apply(instance, Height::new));

        int draw(RandomSource random) {
            return max <= min ? min : min + random.nextInt(max - min + 1);
        }

        static Height pick(List<Height> heights, RandomSource random) {
            int total = heights.stream().mapToInt(Height::weight).sum();
            if (total <= 0) return null;

            int roll = random.nextInt(total);
            for (Height height : heights) {
                roll -= height.weight();
                if (roll < 0) return height;
            }
            return null;
        }
    }
}
