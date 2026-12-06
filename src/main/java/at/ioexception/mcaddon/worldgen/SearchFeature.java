package at.ioexception.mcaddon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bedrock's `minecraft:search_feature`: the volume `search_volume` states round the position it is
 * given, swept one layer at a time along `search_axis`, each position asked whether the feature it
 * names would succeed there. Once `required_successes` positions answer yes, the feature is placed
 * at every one of them; with fewer, nothing is placed.
 *
 * Inside a layer the first of x and y that is not the axis steps fastest, then the first of y and z
 * that is left, as the Bedrock wiki describes. Whether a position would succeed is learnt by placing
 * the feature into a `DryRunLevel` with a random seeded for that position, and the real placement
 * runs from the same seed, so it builds what the trial built.
 */
//? if >=26.3 {
/*public record SearchFeature(Holder<PlacedFeature> placesFeature, BlockPos min, BlockPos max, Direction axis,
    int requiredSuccesses)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record SearchFeature(Holder<PlacedFeature> placesFeature, BlockPos min, BlockPos max, Direction axis,
    int requiredSuccesses)
    implements BedrockFeatures.Config {
//?}
    public static final MapCodec<SearchFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            PlacedFeature.CODEC.fieldOf("places_feature").forGetter(SearchFeature::placesFeature),
            BlockPos.CODEC.fieldOf("min").forGetter(SearchFeature::min),
            BlockPos.CODEC.fieldOf("max").forGetter(SearchFeature::max),
            Direction.CODEC.fieldOf("axis").forGetter(SearchFeature::axis),
            Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("required_successes", 1)
                .forGetter(SearchFeature::requiredSuccesses))
        .apply(instance, SearchFeature::new));

    public MapCodec<SearchFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        Map<BlockPos, Long> found = new LinkedHashMap<>();
        for (BlockPos offset : sweep()) {
            BlockPos at = origin.offset(offset);
            long seed = random.nextLong();
            if (placesFeature.value().place(DryRunLevel.over(level), generator, RandomSource.create(seed), at)) {
                found.put(at, seed);
            }
            if (found.size() >= requiredSuccesses) break;
        }
        if (found.size() < requiredSuccesses) return false;

        found.forEach((at, seed) -> placesFeature.value().place(level, generator, RandomSource.create(seed), at));
        return true;
    }

    /** Every offset of the volume, both corners included, in the order the search visits them. */
    private List<BlockPos> sweep() {
        Direction.Axis searched = axis.getAxis();
        List<Direction.Axis> layer = List.of(Direction.Axis.X, Direction.Axis.Y, Direction.Axis.Z).stream()
            .filter(other -> other != searched).toList();
        Direction.Axis fastest = layer.get(0);
        Direction.Axis slower = layer.get(1);

        List<BlockPos> offsets = new ArrayList<>();
        int low = min.get(searched);
        int high = max.get(searched);
        for (int step = 0; step <= high - low; step++) {
            int along = axis.getAxisDirection() == Direction.AxisDirection.POSITIVE ? low + step : high - step;
            for (int second = min.get(slower); second <= max.get(slower); second++) {
                for (int first = min.get(fastest); first <= max.get(fastest); first++) {
                    int[] at = new int[3];
                    at[searched.ordinal()] = along;
                    at[slower.ordinal()] = second;
                    at[fastest.ordinal()] = first;
                    offsets.add(new BlockPos(at[0], at[1], at[2]));
                }
            }
        }
        return offsets;
    }
}
