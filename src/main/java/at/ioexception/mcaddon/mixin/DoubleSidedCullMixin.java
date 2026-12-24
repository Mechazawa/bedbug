package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Leaves back faces drawn while {@code DoubleSidedCutout} draws the cut out terrain with both sides,
 * where the game sets a pipeline's state, before 26.3. From 26.3 Iris sets the terrain's state itself
 * ({@code IrisDoubleSidedCullMixin}).
 */
@Pseudo
@Mixin(targets = "com.mojang.blaze3d.opengl.GlCommandEncoder")
public abstract class DoubleSidedCullMixin {
    //? if >=26 && <26.3 {
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "applyPipelineState", require = 1,
        at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;isCull()Z"))
    private boolean mcaddon$keepBackFaces(com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> cull) {
        return cull.call(pipeline) && !at.ioexception.mcaddon.client.render.DoubleSidedCutout.drawing();
    }
    //?}
}
