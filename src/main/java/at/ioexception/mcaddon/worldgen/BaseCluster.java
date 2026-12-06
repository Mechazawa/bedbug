package at.ioexception.mcaddon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecorator;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecoratorType;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * A Bedrock `base_cluster`: patches of the tree's base block round the foot of its trunk, the way
 * Java's alter ground decorator lays podzol round a mega spruce, with Bedrock's count, radius and
 * replaceable blocks.
 *
 * A patch is a square of `cluster_radius` with its corners cut, one at each corner of the trunk and
 * one for each of `num_clusters` draws that lands on the edge of the eight by eight square round the
 * trunk. Each column of a patch is searched from two above the trunk's foot down to three below
 * for the first block `may_replace` names, or the first grass or dirt where it names none.
 */
public final class BaseCluster extends TreeDecorator {
    public static final MapCodec<BaseCluster> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            BlockState.CODEC.fieldOf("block").forGetter(cluster -> cluster.block),
            Codec.intRange(0, 64).fieldOf("count").forGetter(cluster -> cluster.count),
            Codec.intRange(0, 8).fieldOf("radius").forGetter(cluster -> cluster.radius),
            SingleBlockFeature.StateMatch.CODEC.listOf().optionalFieldOf("may_replace")
                .forGetter(cluster -> cluster.mayReplace))
        .apply(instance, BaseCluster::new));
    public static final TreeDecoratorType<BaseCluster> TYPE = new TreeDecoratorType<>(CODEC);

    private final BlockState block;
    private final int count;
    private final int radius;
    private final Optional<List<SingleBlockFeature.StateMatch>> mayReplace;

    public BaseCluster(BlockState block, int count, int radius,
        Optional<List<SingleBlockFeature.StateMatch>> mayReplace) {
        this.block = block;
        this.count = count;
        this.radius = radius;
        this.mayReplace = mayReplace;
    }

    @Override
    protected TreeDecoratorType<?> type() {
        return TYPE;
    }

    @Override
    public void place(Context context) {
        List<BlockPos> foot =
            net.minecraft.world.level.levelgen.feature.TreeFeature.getLowestTrunkOrRootOfTree(context);
        if (foot.isEmpty()) return;
        int y = foot.stream().mapToInt(BlockPos::getY).min().getAsInt();
        List<BlockPos> lowest = foot.stream().filter(pos -> pos.getY() == y).toList();
        BlockPos corner = lowest.stream()
            .min(Comparator.<BlockPos>comparingInt(pos -> pos.getX()).thenComparingInt(pos -> pos.getZ()))
            .orElseThrow();
        int width = 1 + lowest.stream().mapToInt(pos -> pos.getX() - corner.getX()).max().getAsInt();

        List.of(corner.offset(-1, 0, -1), corner.offset(width, 0, -1), corner.offset(-1, 0, width),
            corner.offset(width, 0, width)).forEach(middle -> patch(context, middle));
        for (int i = 0; i < count; i++) {
            int draw = context.random().nextInt(64);
            int dx = draw % 8;
            int dz = draw / 8;
            if (dx == 0 || dx == 7 || dz == 0 || dz == 7) patch(context, corner.offset(dx - 3, 0, dz - 3));
        }
    }

    private void patch(Context context, BlockPos middle) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (Math.abs(dx) == radius && Math.abs(dz) == radius && radius > 0) continue;
                column(context, middle.offset(dx, 0, dz));
            }
        }
    }

    private void column(Context context, BlockPos top) {
        for (int dy = 2; dy >= -3; dy--) {
            BlockPos at = top.above(dy);
            if (context.checkBlock(at, this::replaces)) {
                context.setBlock(at, block);
                return;
            }
            if (!context.isAir(at) && dy < 0) return;
        }
    }

    private boolean replaces(BlockState state) {
        return mayReplace.map(listed -> listed.stream().anyMatch(match -> match.matches(state)))
            .orElseGet(() -> state.is(BlockTags.DIRT));
    }
}
