package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Draws Sodium's cut out terrain pass with both sides of each face while {@code DoubleSidedCutout} asks. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer", remap = false)
public abstract class SodiumDoubleSidedCutoutMixin {
    //? if >=26 {
    @org.spongepowered.asm.mixin.injection.Inject(method = "render", require = 0,
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
    private void mcaddon$startPass(org.spongepowered.asm.mixin.injection.callback.CallbackInfo info,
        @com.llamalad7.mixinextras.sugar.Local(argsOnly = true)
        net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass pass) {
        at.ioexception.mcaddon.client.render.DoubleSidedCutout.startPass(
            pass.supportsFragmentDiscard() && !pass.isTranslucent());
    }

    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "render", require = 0,
        at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE", target = "fillCommandBuffer"), index = 6)
    private boolean mcaddon$keepFacesTurnedAway(boolean faceCulling) {
        return faceCulling && !at.ioexception.mcaddon.client.render.DoubleSidedCutout.drawing();
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "render", require = 0,
        at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private void mcaddon$endPass(org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        at.ioexception.mcaddon.client.render.DoubleSidedCutout.endPass();
    }
    //?}
}
