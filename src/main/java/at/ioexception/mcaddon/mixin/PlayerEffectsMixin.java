package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.ClientSession;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Leaves the player's own effects out of what a camera preset draws without them.
 *
 * The light, the fog, the sky, the warp and every shader mod ask the player for its effects as they
 * draw, so the answer is changed where all of them ask. `getEffectBlendFactor` asks `getEffect`.
 */
@Mixin(LivingEntity.class)
public abstract class PlayerEffectsMixin {
    @Inject(method = "hasEffect", at = @At("HEAD"), cancellable = true)
    private void mcaddon$hideHas(Holder<MobEffect> effect, CallbackInfoReturnable<Boolean> info) {
        if ((Object) this instanceof LocalPlayer && ClientSession.current().camera.hidesEffect(effect)) {
            info.setReturnValue(false);
        }
    }

    @Inject(method = "getEffect", at = @At("HEAD"), cancellable = true)
    private void mcaddon$hideGet(Holder<MobEffect> effect, CallbackInfoReturnable<MobEffectInstance> info) {
        if ((Object) this instanceof LocalPlayer && ClientSession.current().camera.hidesEffect(effect)) {
            info.setReturnValue(null);
        }
    }
}
