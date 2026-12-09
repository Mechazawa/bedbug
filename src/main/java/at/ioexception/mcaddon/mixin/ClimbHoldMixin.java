package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.block.AddonBlock;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Java holds a sneaking player on every climbable block but scaffolding. A pack's climbable block
 * holds one only where its `minecraft:climbable` sets `can_hold_position_while_sneaking`, so every
 * other pack block lets the player slide down as scaffolding does.
 */
@Mixin(LivingEntity.class)
public abstract class ClimbHoldMixin {
    @ModifyExpressionValue(method = "handleOnClimbable", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/state/BlockState;is(Ljava/lang/Object;)Z"))
    private boolean mcaddon$slidesLikeScaffolding(boolean scaffolding) {
        BlockState state = ((LivingEntity) (Object) this).getInBlockState();
        return scaffolding || state.getBlock() instanceof AddonBlock block && !block.holdsSneakingClimber();
    }
}
