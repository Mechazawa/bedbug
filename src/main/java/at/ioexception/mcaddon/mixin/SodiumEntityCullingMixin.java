package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Keeps Sodium from culling the players and what is tied to them while a free camera draws them from
 * afar.
 *
 * Sodium leaves an entity undrawn when its box lies in no section of Sodium's own render graph,
 * which ends at the render distance from the camera. From its 26.3 build it asks this before the
 * rest of `EntityRenderer.shouldRender`, so the leash test there no longer saves what the player
 * leads. The frustum still decides. Without Sodium nothing is applied.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", remap = false)
public abstract class SodiumEntityCullingMixin {
    //? if >=26 {
    @org.spongepowered.asm.mixin.injection.Inject(method = "isEntityVisible",
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true, require = 0)
    private void mcaddon$drawFromAfar(net.minecraft.client.renderer.entity.EntityRenderer<?, ?> renderer,
        net.minecraft.world.entity.Entity entity,
        //? if >=26.3 {
        /*float partialTicks,
        *///?}
        org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> info) {
        if (at.ioexception.mcaddon.client.ClientSession.current().camera.drawsFromAfar(entity)) {
            info.setReturnValue(true);
        }
    }
    //?}
}
