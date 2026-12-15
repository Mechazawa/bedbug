package at.ioexception.mcaddon.mixin;

import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Keeps the depth Iris drew the held item and arm into before Java clears the main target's depth for
 * its own hand, so the fire over the view can be hidden behind them ({@code FireOverlay}).
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererHandDepthMixin {
    //? if >=26.3 {
    /*@org.spongepowered.asm.mixin.injection.Inject(method = "render3dHud",
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
    private void mcaddon$keepHandDepth(org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        at.ioexception.mcaddon.client.render.FireOverlay.keepHandDepth();
    }
    *///?} elif >=26.2 {
    @org.spongepowered.asm.mixin.injection.Inject(method = "renderLevel",
        at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture"
                + "(Lcom/mojang/blaze3d/textures/GpuTexture;D)V"))
    private void mcaddon$keepHandDepth(org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        at.ioexception.mcaddon.client.render.FireOverlay.keepHandDepth();
    }
    //?}
}
