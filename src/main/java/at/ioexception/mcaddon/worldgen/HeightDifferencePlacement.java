package at.ioexception.mcaddon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;

import java.util.Optional;

/**
 * Bedrock's `minecraft:height_difference_filter_feature`, as the placement modifier on the feature it
 * wraps.
 *
 * The surface of each column one to `search_radius` blocks away in the four cardinal directions is
 * compared with the height of the position: above it is a rise, below it a drop. A position passes
 * when no column rises or drops more than the `max_allowed_*` differences allow, and when some column
 * rises and some column drops at least as far as the `min_required_*` differences ask. The surface is
 * the heightmap `query.heightmap` reads.
 */
//? if >=26.3 {
/*public final class HeightDifferencePlacement implements PlacementModifier {
*///?} else {
public final class HeightDifferencePlacement extends PlacementModifier {
//?}
    public static final MapCodec<HeightDifferencePlacement> CODEC = RecordCodecBuilder.mapCodec(instance -> instance
        .group(
            Codec.INT.fieldOf("search_radius").forGetter(placement -> placement.radius),
            Codec.INT.optionalFieldOf("min_required_upward_height_diff").forGetter(placement -> placement.minRise),
            Codec.INT.optionalFieldOf("min_required_downward_height_diff").forGetter(placement -> placement.minDrop),
            Codec.INT.optionalFieldOf("max_allowed_upward_height_diff").forGetter(placement -> placement.maxRise),
            Codec.INT.optionalFieldOf("max_allowed_downward_height_diff").forGetter(placement -> placement.maxDrop))
        .apply(instance, HeightDifferencePlacement::new));

    private final int radius;
    private final Optional<Integer> minRise;
    private final Optional<Integer> minDrop;
    private final Optional<Integer> maxRise;
    private final Optional<Integer> maxDrop;

    private HeightDifferencePlacement(int radius, Optional<Integer> minRise, Optional<Integer> minDrop,
        Optional<Integer> maxRise, Optional<Integer> maxDrop) {
        this.radius = radius;
        this.minRise = minRise;
        this.minDrop = minDrop;
        this.maxRise = maxRise;
        this.maxDrop = maxDrop;
    }

    private boolean allows(WorldGenLevel level, BlockPos at) {
        boolean rose = minRise.isEmpty();
        boolean dropped = minDrop.isEmpty();
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            for (int distance = 1; distance <= radius; distance++) {
                BlockPos column = at.relative(direction, distance);
                int difference = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(),
                    column.getZ()) - at.getY();
                int rise = Math.max(difference, 0);
                int drop = Math.max(-difference, 0);
                if (maxRise.isPresent() && rise > maxRise.get() || maxDrop.isPresent() && drop > maxDrop.get()) {
                    return false;
                }
                rose |= minRise.isPresent() && rise >= minRise.get();
                dropped |= minDrop.isPresent() && drop >= minDrop.get();
            }
        }
        return rose && dropped;
    }

    //? if >=26.3 {
    /*@Override
    public void modify(PlacementContext context, RandomSource random, BlockPos origin,
        java.util.function.Consumer<BlockPos> placed) {
        //? if >=26.4 {
        /^if (allows(context.level(), origin)) placed.accept(origin);
        ^///?} else {
        if (allows(context.getLevel(), origin)) placed.accept(origin);
        //?}
    }

    //? if >=26.4 {
    /^@Override
    public net.minecraft.util.InclusiveRange<Integer> modifyXzDomain(
        net.minecraft.util.InclusiveRange<Integer> domain) {
        return domain;
    }
    ^///?}

    @Override
    public MapCodec<HeightDifferencePlacement> codec() {
        return CODEC;
    }
    *///?} else {
    public static final net.minecraft.world.level.levelgen.placement.PlacementModifierType<HeightDifferencePlacement>
        TYPE = () -> CODEC;

    @Override
    public java.util.stream.Stream<BlockPos> getPositions(PlacementContext context, RandomSource random,
        BlockPos origin) {
        return java.util.stream.Stream.of(origin).filter(at -> allows(context.getLevel(), at));
    }

    @Override
    public net.minecraft.world.level.levelgen.placement.PlacementModifierType<?> type() {
        return TYPE;
    }
    //?}
}
