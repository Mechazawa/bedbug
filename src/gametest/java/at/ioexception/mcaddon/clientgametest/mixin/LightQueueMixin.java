package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.clientgametest.LightQueue;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaves the client's queued light updates from the server waiting while a test holds them. */
@Mixin(ClientLevel.class)
public abstract class LightQueueMixin {
    @Inject(method = "pollLightUpdates", at = @At("HEAD"), cancellable = true)
    private void mcaddon$hold(CallbackInfo info) {
        if (LightQueue.held) info.cancel();
    }
}
