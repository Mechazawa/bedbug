package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Leaves back faces drawn while {@code DoubleSidedCutout} draws the cut out terrain with both sides. */
@Pseudo
//? if >=26.3 {
/*@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlRenderPipeline")
*///?} else {
@Mixin(targets = "com.mojang.blaze3d.opengl.GlCommandEncoder")
//?}
public abstract class DoubleSidedCullMixin {
    //? if >=26.3 {
    /*@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "bind", require = 1,
        at = @org.spongepowered.asm.mixin.injection.At(value = "FIELD",
            target = "Lcom/mojang/renderpearl/backend/opengl/GlRenderPipeline;cull:Z"))
    private boolean mcaddon$keepBackFaces(
        com.mojang.renderpearl.backend.opengl.GlRenderPipeline pipeline,
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> cull) {
        return cull.call(pipeline) && !at.ioexception.mcaddon.client.render.DoubleSidedCutout.drawing();
    }
    *///?} else if >=26 {
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "applyPipelineState", require = 1,
        at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;isCull()Z"))
    private boolean mcaddon$keepBackFaces(com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> cull) {
        return cull.call(pipeline) && !at.ioexception.mcaddon.client.render.DoubleSidedCutout.drawing();
    }
    //?}
}
