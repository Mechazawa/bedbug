package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Builds Iris's pipeline for Sodium's cut out terrain with no face culling while Bedbug Vibrant is the
 * chosen pack, from 26.3, where Iris 1.12 works a pipeline's cull state out once as it builds it, on
 * OpenGL and on Vulkan. Iris builds its pipelines again as it loads a pack, so another pack keeps
 * the culling the game asks for.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.backend.PipelineState", remap = false)
public abstract class IrisDoubleSidedCullMixin {
    //? if >=26.4 {
    /*@org.spongepowered.asm.mixin.injection.Inject(method = "cull", require = 0, cancellable = true,
        at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private static void mcaddon$keepBackFaces(com.mojang.blaze3d.pipeline.RenderPipeline pipeline, boolean shadow,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cull) {
        if (pipeline != null && at.ioexception.mcaddon.client.render.DoubleSidedCutout.builtWithoutCulling(
            pipeline.getLocation())) {
            cull.setReturnValue(false);
        }
    }
    *///?} else if >=26.3 {
    /*@org.spongepowered.asm.mixin.injection.Inject(method = "cull", require = 0, cancellable = true,
        at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private static void mcaddon$keepBackFaces(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline,
        boolean shadow, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cull) {
        if (pipeline != null && at.ioexception.mcaddon.client.render.DoubleSidedCutout.builtWithoutCulling(
            pipeline.getLocation())) {
            cull.setReturnValue(false);
        }
    }
    *///?}
}
