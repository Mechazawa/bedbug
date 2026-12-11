package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.bedrock.grading.GradeUniforms;
import at.ioexception.mcaddon.client.render.GradePass;
import at.ioexception.mcaddon.clientgametest.UngradedFrame;
import com.mojang.blaze3d.pipeline.RenderTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands the main target to {@link UngradedFrame} before the colour grade draws over it. */
@Mixin(value = GradePass.class, remap = false)
public abstract class UngradedFrameMixin {
    @Inject(method = "draw", at = @At("HEAD"))
    private static void mcaddon$readUngraded(RenderTarget target, GradeUniforms grade, CallbackInfo info) {
        UngradedFrame.read(target);
    }
}
