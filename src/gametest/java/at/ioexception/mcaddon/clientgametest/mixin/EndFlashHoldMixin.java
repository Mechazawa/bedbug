package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.clientgametest.EndSkyClientGameTest;
import net.minecraft.client.renderer.EndFlashState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Holds the End flash where a test set it, which the End's clock otherwise moves on every tick. */
@Mixin(EndFlashState.class)
public abstract class EndFlashHoldMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void mcaddon$hold(long clockTime, CallbackInfo info) {
        if (EndSkyClientGameTest.holdsFlash()) info.cancel();
    }
}
