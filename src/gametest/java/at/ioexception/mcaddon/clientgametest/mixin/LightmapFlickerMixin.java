package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.clientgametest.CaptureClientGameTest;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Holds block light's flicker at nothing while the capture runs, so the lightmap is the same every tick. */
@Mixin(LightmapRenderStateExtractor.class)
public abstract class LightmapFlickerMixin {
    @Shadow
    private float blockLightFlicker;

    @Shadow
    private boolean needsUpdate;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void mcaddon$holdFlicker(CallbackInfo info) {
        if (!CaptureClientGameTest.steadyLight) return;
        blockLightFlicker = 0;
        needsUpdate = true;
        info.cancel();
    }
}
