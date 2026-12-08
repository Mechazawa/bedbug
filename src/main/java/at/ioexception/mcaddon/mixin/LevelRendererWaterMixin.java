package at.ioexception.mcaddon.mixin;

import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
//? if <26.4 {
import at.ioexception.mcaddon.client.render.WaterMedia;
import at.ioexception.mcaddon.client.render.WaterSurfacePass;
import net.minecraft.client.renderer.LevelTargetBundle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?}
//? if <26.3 {
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.framegraph.FramePass;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.ResourceHandle;
import net.minecraft.client.renderer.state.level.CameraRenderState;
//?} elif <26.4 {
/*import net.minecraft.client.renderer.state.level.LevelRenderState;
*///?}

/**
 * Runs the water surface pass between the level's opaque and translucent layers, while Fabulous
 * graphics keep them apart.
 *
 * Up to 26.2 the pass is a frame pass of its own between the main pass and the transparency chain,
 * reading the translucent target's depth and clearing the water surfaces it draws itself out of the
 * translucent target's colour. On 26.3 it runs inside the main pass, once order
 * independent transparency has found the nearest translucent depth and before it composes the
 * layer over the main target. 26.4 draws the whole of that inside one render pass, where no other
 * pass can run, so this does nothing there.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererWaterMixin {
    //? if <26.4 {
    @Shadow
    @Final
    private LevelTargetBundle targets;
    //?}

    //? if <26.3 {
    //? if >=26.2 {
    @Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/renderer/LevelRenderer;addMainPass"))
    //?} else {
    /*@Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/renderer/LevelRenderer;addMainPass"))
    *///?}
    private void mcaddon$seeUnderWaterSurfaces(CallbackInfo info, @Local FrameGraphBuilder frame,
        @Local(argsOnly = true) CameraRenderState camera) {
        if (targets.translucent == null || WaterMedia.fromAbove() == null) return;

        FramePass pass = frame.addPass("mcaddon water surface");
        targets.main = pass.readsAndWrites(targets.main);
        targets.translucent = pass.readsAndWrites(targets.translucent);
        ResourceHandle<RenderTarget> main = targets.main;
        ResourceHandle<RenderTarget> translucent = targets.translucent;
        pass.executes(() -> WaterSurfacePass.draw(main.get(), translucent.get().getDepthTextureView(), 0, camera,
            translucent.get().getColorTextureView()));
    }
    //?} elif <26.4 {
    /*@Shadow
    @Final
    private LevelRenderState levelRenderState;

    // The nearest bound's device depth is the third channel of the depth bounds target.
    @Inject(method = "executeOit", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/systems/RenderSystem;getSamplerCache()Lcom/mojang/blaze3d/systems/SamplerCache;"))
    private void mcaddon$seeUnderWaterSurfaces(CallbackInfo info) {
        if (WaterMedia.fromAbove() == null) return;
        WaterSurfacePass.draw(targets.main.get(), targets.depthBounds.get().getColorTextureView(), 2,
            levelRenderState.cameraRenderState, null);
    }
    *///?}
}
