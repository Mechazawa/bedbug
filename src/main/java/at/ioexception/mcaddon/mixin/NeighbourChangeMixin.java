package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.server.ServerSession;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tells the add-on blocks beside a block set to another state that their neighbour changed. */
@Mixin(LevelChunk.class)
public abstract class NeighbourChangeMixin {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void mcaddon$noteNeighbourChange(CallbackInfoReturnable<BlockState> info,
        @Local(argsOnly = true) BlockPos pos, @Local(argsOnly = true) BlockState state) {
        BlockState before = info.getReturnValue();
        if (before != null && ((LevelChunk) (Object) this).getLevel() instanceof ServerLevel level) {
            ServerSession.of(level.getServer()).neighbourChanges.changed(level, pos.immutable(), before, state);
        }
    }
}
