package at.ioexception.mcaddon.mixin;

import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import org.spongepowered.asm.mixin.Mixin;

/**
 * In first person Bedrock casts no sun shadow of what the player holds, and in third person it casts
 * the whole of it (FINDINGS-RE section 122.4). Iris draws the player the camera belongs to into Bedbug
 * Vibrant's shadow map in first person too, so this layer submits nothing to that map there.
 * `AttachableLayer` leaves out a held item's attachable the same way.
 */
@Mixin(ItemInHandLayer.class)
public abstract class ItemInHandShadowMixin {
    //? if >=26 {
    @org.spongepowered.asm.mixin.injection.Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;"
        + "Lnet/minecraft/client/renderer/SubmitNodeCollector;I"
        + "Lnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;FF)V",
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
    private void mcaddon$noShadowInFirstPerson(com.mojang.blaze3d.vertex.PoseStack poseStack,
        net.minecraft.client.renderer.SubmitNodeCollector collector, int light,
        net.minecraft.client.renderer.entity.state.ArmedEntityRenderState state, float yaw, float pitch,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        if (state instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState avatar
            && at.ioexception.mcaddon.client.render.VibrantPack.leavesOutHeldItemsOf(avatar.id)) {
            info.cancel();
        }
    }
    //?}
}
