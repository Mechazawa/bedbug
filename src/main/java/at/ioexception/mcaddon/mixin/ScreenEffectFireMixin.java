package at.ioexception.mcaddon.mixin;

import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;

/** Draws Bedrock's fire box in place of Java's fire over the view while the Bedbug Vibrant pack draws. */
@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectFireMixin {
    //? if >=26.2 {
    @org.spongepowered.asm.mixin.injection.Inject(method = "submitFire",
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
    private static void mcaddon$bedrockFire(com.mojang.blaze3d.vertex.PoseStack poseStack,
        net.minecraft.client.renderer.SubmitNodeCollector collector,
        net.minecraft.client.renderer.texture.TextureAtlasSprite sprite,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        if (!at.ioexception.mcaddon.client.render.FireOverlay.replacesJavas()) return;
        at.ioexception.mcaddon.client.render.FireOverlay.draw(sprite);
        info.cancel();
    }
    //?}
}
