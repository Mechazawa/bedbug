package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.SkyPass;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands the sky pass the projection and the view rotation the world is about to be drawn with. */
@Mixin(GameRenderer.class)
public abstract class GameRendererSkyMixin {
    //? if >=26.2 {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/LevelRenderer;render"))
    //?} else {
    /*@Inject(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel"))
    *///?}
    private void mcaddon$lookAtSky(CallbackInfo info, @Local Matrix4f projection, @Local CameraRenderState camera) {
        SkyPass.look(projection, camera.viewRotationMatrix);
    }
}
