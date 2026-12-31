package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.UnlitBlockChecks;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps the light check of a block set on the client while its chunk's light is off ({@link UnlitBlockChecks}). */
@Mixin(LevelChunk.class)
public abstract class UnlitBlockCheckMixin {
    @WrapOperation(method = "setBlockState", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;checkBlock(Lnet/minecraft/core/BlockPos;)V"))
    private void mcaddon$keepUnlitCheck(LevelLightEngine engine, BlockPos pos, Operation<Void> check) {
        check.call(engine, pos);
        if (((LevelChunk) (Object) this).getLevel() instanceof UnlitBlockChecks checks
            && !engine.lightOnInColumn(SectionPos.getZeroNode(SectionPos.blockToSectionCoord(pos.getX()),
                SectionPos.blockToSectionCoord(pos.getZ())))) {
            checks.mcaddon$checkOnceLit(pos);
        }
    }
}
