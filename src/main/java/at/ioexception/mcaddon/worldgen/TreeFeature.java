package at.ioexception.mcaddon.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.List;
import java.util.Optional;

/**
 * Bedrock's `minecraft:tree_feature`: a Java tree, grown only on a block the pack's `may_grow_on`
 * names, into the blocks its `may_replace` names, with room past the blocks `may_grow_through` names.
 *
 * Java's tree asks one rule of every block, air or `#replaceable_by_trees`, both when it measures
 * its room and when it places. While this tree grows, `TreeRoomMixin` asks `frees` instead.
 */
//? if >=26.3 {
/*public record TreeFeature(Holder<PlacedFeature> tree, Optional<List<SingleBlockFeature.StateMatch>> mayGrowOn,
    Optional<List<SingleBlockFeature.StateMatch>> mayReplace,
    Optional<List<SingleBlockFeature.StateMatch>> mayGrowThrough)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record TreeFeature(Holder<PlacedFeature> tree, Optional<List<SingleBlockFeature.StateMatch>> mayGrowOn,
    Optional<List<SingleBlockFeature.StateMatch>> mayReplace,
    Optional<List<SingleBlockFeature.StateMatch>> mayGrowThrough)
    implements BedrockFeatures.Config {
//?}
    public static final MapCodec<TreeFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            PlacedFeature.CODEC.fieldOf("tree").forGetter(TreeFeature::tree),
            SingleBlockFeature.StateMatch.CODEC.listOf().optionalFieldOf("may_grow_on")
                .forGetter(TreeFeature::mayGrowOn),
            SingleBlockFeature.StateMatch.CODEC.listOf().optionalFieldOf("may_replace")
                .forGetter(TreeFeature::mayReplace),
            SingleBlockFeature.StateMatch.CODEC.listOf().optionalFieldOf("may_grow_through")
                .forGetter(TreeFeature::mayGrowThrough))
        .apply(instance, TreeFeature::new));

    private static final ThreadLocal<TreeFeature> GROWING = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> MEASURING = ThreadLocal.withInitial(() -> false);

    public MapCodec<TreeFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        BlockState ground = level.getBlockState(origin.below());
        if (mayGrowOn.isPresent() && mayGrowOn.get().stream().noneMatch(match -> match.matches(ground))) {
            return false;
        }
        if (mayReplace.isEmpty() && mayGrowThrough.isEmpty()) {
            return tree.value().place(level, generator, random, origin);
        }

        TreeFeature outer = GROWING.get();
        GROWING.set(this);
        try {
            return tree.value().place(level, generator, random, origin);
        } finally {
            GROWING.set(outer);
        }
    }

    /** The pack tree growing on this thread, or null while Java's own rule stands. */
    public static TreeFeature growing() {
        return GROWING.get();
    }

    /** Marks the stretch in which Java measures the room the trunk has. */
    public static void measuring(boolean measuring) {
        MEASURING.set(measuring);
    }

    /**
     * Whether the tree may take the block. Air is always free. A tree listing no `may_replace` keeps
     * Java's rule for what it replaces, and while Java measures its room a block `may_grow_through`
     * lists is free as well.
     */
    public boolean frees(BlockState state) {
        if (state.isAir()) return true;
        boolean replaceable = mayReplace.map(listed -> listed.stream().anyMatch(match -> match.matches(state)))
            .orElseGet(() -> state.is(BlockTags.REPLACEABLE_BY_TREES));
        return replaceable || MEASURING.get()
            && mayGrowThrough.map(listed -> listed.stream().anyMatch(match -> match.matches(state))).orElse(false);
    }
}
