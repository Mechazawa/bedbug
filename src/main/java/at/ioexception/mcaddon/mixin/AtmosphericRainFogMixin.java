package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Keeps Java's rain fog out of a frame the Bedbug Vibrant pack draws. Java pulls its atmospheric fog to
 * start 160 blocks behind the eye and end 256 blocks nearer in rain, by a share it eases toward the
 * rain level at the camera, and only while the camera's own sky light is over 8. Bedrock has no such
 * fog: its weather fog is a fog stack setting. The eased share also reached the frame as whatever it
 * stood at when a picture was taken, so one scene came out fogged or clear from run to run. Before 26
 * there is no such class.
 */
@Pseudo
@Mixin(targets = "net.minecraft.client.renderer.fog.environment.AtmosphericFogEnvironment")
public abstract class AtmosphericRainFogMixin {
    //? if >=26 {
    @org.spongepowered.asm.mixin.Shadow
    private float rainFogMultiplier;

    @org.spongepowered.asm.mixin.injection.Inject(method = "updateRainFogState",
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
    private void mcaddon$noRainFog(net.minecraft.client.Camera camera,
        net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.client.DeltaTracker delta,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        if (!at.ioexception.mcaddon.client.render.VibrantPack.drawing()) return;

        rainFogMultiplier = 0;
        info.cancel();
    }
    //?}
}
