package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.worldgen.TreeFeature;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelSimulatedReader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hands Java's tree rule for a free block to the pack tree growing, while one grows. */
@Mixin(net.minecraft.world.level.levelgen.feature.TreeFeature.class)
abstract class TreeRoomMixin {
    @Inject(method = "validTreePos", at = @At("HEAD"), cancellable = true)
    private static void mcaddon$packRule(LevelSimulatedReader level, BlockPos pos,
        CallbackInfoReturnable<Boolean> cir) {
        TreeFeature tree = TreeFeature.growing();
        if (tree != null) cir.setReturnValue(level.isStateAtPosition(pos, tree::frees));
    }

    @Inject(method = "getMaxFreeTreeHeight", at = @At("HEAD"))
    private void mcaddon$startMeasuring(CallbackInfoReturnable<Integer> cir) {
        TreeFeature.measuring(true);
    }

    @Inject(method = "getMaxFreeTreeHeight", at = @At("RETURN"))
    private void mcaddon$stopMeasuring(CallbackInfoReturnable<Integer> cir) {
        TreeFeature.measuring(false);
    }
}
