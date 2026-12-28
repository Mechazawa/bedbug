package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.ClientSession;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Draws the players and what is tied to them from afar while a free camera stands away from them.
 *
 * Java leaves an entity undrawn past a distance from the camera that grows with its size, which a
 * free camera flying away from the player passes. The frustum still decides.
 */
@Mixin(Entity.class)
public abstract class EntityRenderDistanceMixin {
    @Inject(method = "shouldRender(DDD)Z", at = @At("HEAD"), cancellable = true)
    private void mcaddon$drawFromAfar(double cameraX, double cameraY, double cameraZ,
        CallbackInfoReturnable<Boolean> info) {
        if (ClientSession.current().camera.drawsFromAfar((Entity) (Object) this)) info.setReturnValue(true);
    }
}
