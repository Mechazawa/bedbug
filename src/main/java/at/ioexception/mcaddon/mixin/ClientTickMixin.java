package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.PlayerCamera;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the client's game tick, where the player's effects count for play. */
@Mixin(Minecraft.class)
public abstract class ClientTickMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void mcaddon$startTick(CallbackInfo info) {
        PlayerCamera.ticking(true);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void mcaddon$endTick(CallbackInfo info) {
        PlayerCamera.ticking(false);
    }
}
