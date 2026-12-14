package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Leaves out Java's End sky cube and its flash quad while the Bedbug Vibrant pack draws Bedrock's End
 * sky over every sky pixel. Bedrock draws no flash in the sky itself, only the light it throws, and the
 * cube writes depth, which would hide its pixels from the pack's sky. Before 26 there is no End flash.
 */
@Pseudo
@Mixin(targets = "net.minecraft.client.renderer.SkyRenderer")
public abstract class EndSkyMixin {
    //? if >=26 {
    @org.spongepowered.asm.mixin.injection.Inject(method = {"renderEndSky", "renderEndFlash"},
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
    private void mcaddon$leaveOutEndSky(org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        if (at.ioexception.mcaddon.client.render.EndSky.drawn(net.minecraft.client.Minecraft.getInstance())) {
            info.cancel();
        }
    }
    //?}
}
