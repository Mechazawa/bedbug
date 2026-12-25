package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Keeps one face of two touching leaves as Bedrock's mesher does (`LeafPairs`). Sodium meshes the
 * terrain whenever Iris draws. Without Sodium nothing is applied.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.model.AbstractBlockRenderContext", remap = false)
public abstract class SodiumLeafPairsMixin {
    //? if >=26 {
    @org.spongepowered.asm.mixin.Shadow(remap = false)
    protected net.minecraft.client.renderer.block.BlockAndTintGetter level;

    @org.spongepowered.asm.mixin.Shadow(remap = false)
    protected net.minecraft.world.level.block.state.BlockState state;

    @org.spongepowered.asm.mixin.Shadow(remap = false)
    protected net.minecraft.core.BlockPos pos;

    @org.spongepowered.asm.mixin.injection.Inject(method = "shouldDrawSide", require = 0, cancellable = true,
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
    private void mcaddon$leafPair(net.minecraft.core.Direction facing,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> info) {
        if (!at.ioexception.mcaddon.client.render.LeafPairs.between(state, level, pos, facing)) return;
        info.setReturnValue(at.ioexception.mcaddon.client.render.LeafPairs.keeps(level, pos, facing));
    }
    //?}
}
