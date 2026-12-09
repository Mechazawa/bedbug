package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.bedrock.water.WaterFrame;
import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.WaterMedia;
import at.ioexception.mcaddon.client.render.WaterPass;
import at.ioexception.mcaddon.client.render.WaterSurfacePass;
import at.ioexception.mcaddon.platform.Platform;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sees the level through the water the camera is in, after the level is drawn and before the held
 * hand, as `WaterPass` says.
 *
 * While the pass draws, its extinction is what dims the distance under water, so Java's own water
 * fog is moved out to the render distance, where it still hides the edge of the loaded world.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererWaterMixin {
    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/fog/FogRenderer;updateBuffer"))
    private FogData mcaddon$liftWaterFog(FogData fog) {
        WaterSurfacePass.fogWith(fog);
        Minecraft client = Minecraft.getInstance();
        float reach = PlayerFog.renderDistanceBlocks();
        //? if >=26.2 {
        net.minecraft.client.Camera camera = client.gameRenderer.mainCamera();
        //?} else {
        /*net.minecraft.client.Camera camera = client.gameRenderer.getMainCamera();
        *///?}
        WaterFrame frame = client.level == null ? null : WaterMedia.at(client.level, camera,
            client.getDeltaTracker().getGameTimeDeltaPartialTick(false), reach);
        if (frame == null) return fog;

        fog.environmentalStart = reach;
        fog.environmentalEnd = reach;
        return fog;
    }

    //? if >=26.2 {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/LevelRenderer;render"))
    //?} else {
    /*@Inject(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel"))
    *///?}
    private void mcaddon$keepProjection(CallbackInfo info, @Local Matrix4f projection) {
        WaterSurfacePass.projectWith(projection);
    }

    //? if >=26.2 {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/renderer/LevelRenderer;render"))
    //?} else {
    /*@Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel"))
    *///?}
    private void mcaddon$seeThroughWater(CallbackInfo info, @Local Matrix4f projection,
        @Local CameraRenderState camera) {
        WaterPass.draw(Platform.mainRenderTarget(Minecraft.getInstance()), projection, camera.viewRotationMatrix,
            camera.pos, WaterMedia.current());
    }
}
