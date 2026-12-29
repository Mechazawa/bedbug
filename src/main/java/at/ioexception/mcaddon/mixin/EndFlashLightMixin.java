package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Lays a pack's End flash over the lightmap Java's own End flash has raised.
 *
 * The lightmap's render state is extracted once per update, Java's flash raising the sky light
 * factor by its intensity, a third of it under a boss's world fog. Before 26 there is no such class.
 */
@Pseudo
@Mixin(targets = "net.minecraft.client.renderer.LightmapRenderStateExtractor")
public abstract class EndFlashLightMixin {
    //? if >=26 {
    @org.spongepowered.asm.mixin.injection.Inject(method = "extract",
        at = @org.spongepowered.asm.mixin.injection.At("TAIL"))
    private void mcaddon$lightPackFlash(net.minecraft.client.renderer.state.LightmapRenderState state,
        float partialTicks, org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
        if (!state.needsUpdate || client.level == null || client.getCameraEntity() == null) return;

        net.minecraft.client.renderer.EndFlashState flash = client.level.endFlashState();
        if (flash == null || client.options.hideLightningFlash().get()) return;

        float intensity = flash.getIntensity(partialTicks);
        boolean bossFog = at.ioexception.mcaddon.platform.PlatformRender.bossWorldFog(client);
        at.ioexception.mcaddon.client.render.EndFlash.light(state, client.level,
            client.level.getBiome(at.ioexception.mcaddon.platform.PlatformRender.mainCamera(client).blockPosition()),
            bossFog ? intensity / 3 : intensity);
    }
    //?}
}
