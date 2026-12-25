package at.ioexception.mcaddon.client.render;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Which faces between two leaves Bedrock's mesher draws (FINDINGS-RE 113.4 and 114.4, read from the
 * Bedrock client 1.26.65.1). Of two touching leaves, any kinds, one quad is kept: the +x face of the
 * leaf with the lower x, the +z face of the leaf with the lower z and the -y face of the upper leaf.
 * It is drawn only when each leaf has a neighbour that leaves its faces open, and the cut out pass
 * draws it from both sides (`DoubleSidedCutout`). Java draws both faces of every pair.
 */
public final class LeafPairs {
    private LeafPairs() {
    }

    /**
     * Whether the face of `self`, at `pos`, toward its `facing` side follows Bedrock's pair rule: two
     * leaves, while Bedbug Vibrant draws.
     */
    public static boolean between(BlockState self, BlockGetter level, BlockPos pos, Direction facing) {
        return self.is(BlockTags.LEAVES) && level.getBlockState(pos.relative(facing)).is(BlockTags.LEAVES)
            && VibrantPack.drawing();
    }

    /** Whether the leaf at `pos` draws its face toward the leaf on its `facing` side. */
    public static boolean keeps(BlockGetter level, BlockPos pos, Direction facing) {
        return (facing == Direction.EAST || facing == Direction.SOUTH || facing == Direction.DOWN)
            && touchesAir(level, pos) && touchesAir(level, pos.relative(facing));
    }

    /**
     * Whether the leaf at `pos` has a neighbour that leaves a face open. Glass counts as open and stone
     * does not (114.4). Decided here for the blocks 114 did not read: a neighbour is open when it is
     * no leaf and its face toward the leaf does not occlude the whole face, so a slab, a fence or
     * water is open.
     */
    private static boolean touchesAir(BlockGetter level, BlockPos pos) {
        for (Direction side : Direction.values()) {
            BlockState neighbour = level.getBlockState(pos.relative(side));
            if (!neighbour.is(BlockTags.LEAVES)
                && !Block.isShapeFullBlock(neighbour.getFaceOcclusionShape(side.getOpposite()))) {
                return true;
            }
        }
        return false;
    }
}
