package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.ColourGrading;
import at.ioexception.mcaddon.client.render.GradePass;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Grades the world's frame once it is drawn, the hand included, and before the screen effects (the
 * fire, the block in the face, a totem) and the HUD, which are laid over the graded frame as Java lays
 * them over its own. Under Bedbug Vibrant the frame reaching the grade is encoded (`encodeFrame`), and
 * a screen effect blended over it would be read back as some other light.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererGradeMixin {
    //? if >=26.3 {
    /*@Inject(method = "render3dHud", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/ScreenEffectRenderer;submit"))
    *///?} elif >=26.2 {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/ScreenEffectRenderer;submit"))
    //?} elif >=26 {
    /*@Inject(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/ScreenEffectRenderer;renderScreenEffect"))
    *///?} elif >=1.21 {
    /*@Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V"))
    *///?} else {
    /*@Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(FJLcom/mojang/blaze3d/vertex/PoseStack;)V"))
    *///?}
    private void mcaddon$grade(CallbackInfo info) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return;

        GradePass.draw(PlatformRender.mainRenderTarget(client), ColourGrading.at(client.level,
            PlatformRender.cameraPosition()));
    }
}
