package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.VolumetricFogPass;
import at.ioexception.mcaddon.platform.Platform;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the volumetric air once the world is drawn and before the depth buffer is cleared for the
 * hand, so the pass still sees the world's depth and the hand is drawn over the fog.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererVolumetricFogMixin {
    @Shadow
    @Final
    private Camera mainCamera;

    //? if >=26.2 {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/renderer/LevelRenderer;render"))
    //?} else {
    /*@Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel"))
    *///?}
    private void mcaddon$volumetricFog(CallbackInfo info, @Local Matrix4f projection,
        @Local CameraRenderState camera) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return;

        VolumetricFogPass.draw(Platform.mainRenderTarget(client), VolumetricFogPass.frame(client.level, mainCamera,
            camera, client.getDeltaTracker().getGameTimeDeltaPartialTick(false)), projection,
            camera.viewRotationMatrix);
    }
}
