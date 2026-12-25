package at.ioexception.mcaddon.client.render;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The ambient occlusion Bedrock's mesher gives the corner of a leaf face (FINDINGS-RE section 113.3,
 * read from the Bedrock client 1.26.65.1): of the block in front of the face, the two blocks beside it
 * that touch the corner and the block diagonal to the corner, all in the layer the face looks into,
 * each that counts takes a step of 0.2 off. Java's smooth lighting counts the same four blocks with the
 * same step, but where both side blocks are opaque it reads a side block a second time in place of the
 * diagonal, so two logs beside a corner with air between them darken it three steps where Bedrock
 * darkens it two. Leaves, logs and stone count, and glass, ice and a bottom slab do not (114.4).
 */
public final class LeafOcclusion {
    private LeafOcclusion() {
    }

    /** Whether the faces of the block at `pos` take Bedrock's leaf occlusion: a leaf, while Bedbug Vibrant draws. */
    public static boolean appliesTo(BlockGetter level, BlockPos pos) {
        return VibrantPack.drawing() && level.getBlockState(pos).is(BlockTags.LEAVES);
    }

    /**
     * Whether a block Java's occlusion counts (a full collision shape) and that does not render solid
     * counts beside a leaf face: a leaf does, and a see-through block such as ice does not. Decided
     * here for the blocks 114.4 did not read: every such block but a leaf counts nothing.
     */
    public static boolean counts(BlockState state) {
        return state.is(BlockTags.LEAVES);
    }
}
