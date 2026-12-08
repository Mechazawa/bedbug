package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.SkyPass;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lays Bedrock's sky over the sky disc Java has just drawn, before its sun, moon and stars. */
@Mixin(SkyRenderer.class)
public abstract class SkyRendererScatteringMixin {
    //? if >=26.4 {
    /*@Inject(method = "prepare", at = @At("HEAD"))
    private void mcaddon$prepareSky(net.minecraft.client.renderer.state.level.SkyRenderState state,
        CallbackInfo info) {
        SkyPass.prepare();
    }

    @Inject(method = "renderSkyDisc", at = @At("TAIL"))
    private void mcaddon$scatterSky(com.mojang.renderpearl.api.commands.RenderPass pass, org.joml.Vector3fc colour,
        CallbackInfo info) {
        SkyPass.draw(pass);
    }
    *///?} elif >=26.3 {
    /*@Inject(method = "render", at = @At("HEAD"))
    private void mcaddon$prepareSky(com.mojang.renderpearl.api.buffers.GpuBufferSlice fog,
        net.minecraft.client.renderer.state.level.SkyRenderState state, CallbackInfo info) {
        SkyPass.prepare();
    }

    @Inject(method = "renderSkyDisc", at = @At("TAIL"))
    private void mcaddon$scatterSky(com.mojang.renderpearl.api.commands.RenderPass pass, org.joml.Vector3fc colour,
        CallbackInfo info) {
        SkyPass.draw(pass);
    }
    *///?} else {
    @Inject(method = "renderSkyDisc", at = @At("TAIL"))
    private void mcaddon$scatterSky(int colour, CallbackInfo info) {
        SkyPass.drawOverDisc();
    }
    //?}
}
