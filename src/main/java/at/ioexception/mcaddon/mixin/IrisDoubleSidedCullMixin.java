package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Leaves back faces drawn while {@code DoubleSidedCutout} draws the cut out terrain with both sides,
 * where Iris 1.12 and later sets a pipeline's state itself, on OpenGL.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.opengl.GlGraphicsShader$Pipeline", remap = false)
public abstract class IrisDoubleSidedCullMixin {
    //? if >=26.3 {
    /*@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "applyState", require = 0,
        at = @org.spongepowered.asm.mixin.injection.At(value = "FIELD",
            target = "Lnet/irisshaders/iris/opengl/GlGraphicsShader$Pipeline;cull:Z"))
    private boolean mcaddon$keepBackFaces(net.irisshaders.iris.opengl.GlGraphicsShader.Pipeline pipeline,
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> cull) {
        return cull.call(pipeline) && !at.ioexception.mcaddon.client.render.DoubleSidedCutout.drawing();
    }
    *///?}
}
