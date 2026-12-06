package at.ioexception.mcaddon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecorator;
import net.minecraft.world.level.levelgen.feature.treedecorators.TreeDecoratorType;

import java.util.List;

/**
 * A Bedrock `trunk_decoration`, `canopy_decoration` or `root_decoration`: off every side of a log,
 * a leaf or a root that holds air, at `decoration_chance`, a run of blocks stepping `step_direction`
 * from that side, one block per step, stopping at the first block that is not air.
 *
 * A block with a face property for the side it hangs against, such as a vine, is turned to face the
 * block it hangs from.
 */
public final class TreeDecoration extends TreeDecorator {
    public static final MapCodec<TreeDecoration> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Part.CODEC.fieldOf("on").forGetter(decoration -> decoration.on),
            Codec.floatRange(0, 1).fieldOf("chance").forGetter(decoration -> decoration.chance),
            BlockState.CODEC.listOf(1, 64).fieldOf("blocks").forGetter(decoration -> decoration.blocks),
            Step.CODEC.fieldOf("step").forGetter(decoration -> decoration.step))
        .apply(instance, TreeDecoration::new));
    public static final TreeDecoratorType<TreeDecoration> TYPE = new TreeDecoratorType<>(CODEC);

    private final Part on;
    private final float chance;
    private final List<BlockState> blocks;
    private final Step step;

    public TreeDecoration(Part on, float chance, List<BlockState> blocks, Step step) {
        this.on = on;
        this.chance = chance;
        this.blocks = blocks;
        this.step = step;
    }

    @Override
    protected TreeDecoratorType<?> type() {
        return TYPE;
    }

    @Override
    public void place(Context context) {
        List<BlockPos> parts = switch (on) {
            case LOGS -> context.logs();
            case LEAVES -> context.leaves();
            case ROOTS -> context.roots();
        };
        List.copyOf(parts).forEach(part -> Direction.Plane.HORIZONTAL.forEach(side -> {
            if (context.random().nextFloat() >= chance) return;
            BlockPos at = part.relative(side);
            for (BlockState block : blocks) {
                if (!context.isAir(at)) return;
                context.setBlock(at, facing(block, side.getOpposite()));
                at = step.next(at, side);
            }
        }));
    }

    private static BlockState facing(BlockState block, Direction toward) {
        BooleanProperty face = PipeBlock.PROPERTY_BY_DIRECTION.get(toward);
        return block.hasProperty(face) ? block.setValue(face, true) : block;
    }

    public enum Part implements StringRepresentable {
        LOGS, LEAVES, ROOTS;

        static final Codec<Part> CODEC = StringRepresentable.fromEnum(Part::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Where each block of the run goes from the one before: down, up, or out from the side it hangs on. */
    public enum Step implements StringRepresentable {
        DOWN, UP, OUT;

        static final Codec<Step> CODEC = StringRepresentable.fromEnum(Step::values);

        BlockPos next(BlockPos at, Direction side) {
            return switch (this) {
                case DOWN -> at.below();
                case UP -> at.above();
                case OUT -> at.relative(side);
            };
        }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }
}
