package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.clientgametest.CaptureClientGameTest;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Holds the shader pack's `frameTimeCounter` still while the capture runs, so waves and caustics stand still. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.uniforms.SystemTimeUniforms$Timer", remap = false)
public abstract class IrisTimerMixin {
    @Inject(method = "getFrameTimeCounter", at = @At("HEAD"), cancellable = true, require = 0)
    private void mcaddon$pinForCapture(CallbackInfoReturnable<Float> info) {
        float pinned = CaptureClientGameTest.irisSeconds;
        if (!Float.isNaN(pinned)) {
            info.setReturnValue(pinned);
        }
    }
}
