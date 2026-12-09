package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Lets an add-on entity carrying `minecraft:can_stand_on_brittle_ice` stand on brittle ice without
 * cracking it.
 *
 * Java spares the entity types in its `does_not_break_brittle_ice` tag, and a component group can
 * bring the component in partway through an entity's life, so the entity is asked first. Brittle ice
 * is in Java from 26.4.
 */
@Pseudo
@Mixin(targets = "net.minecraft.world.level.block.BrittleIceBlock")
public abstract class BrittleIceBlockMixin {
    //? if >=26.4 {
    /*@org.spongepowered.asm.mixin.injection.Inject(method = "shouldEntityIncreaseCracking",
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true)
    private void mcaddon$standOn(net.minecraft.world.entity.Entity entity, net.minecraft.core.BlockPos pos,
        net.minecraft.server.level.ServerLevel level,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> info) {
        if (entity instanceof at.ioexception.mcaddon.entity.AddonEntity addon && addon.standsOnBrittleIce()) {
            info.setReturnValue(false);
        }
    }
    *///?}
}
