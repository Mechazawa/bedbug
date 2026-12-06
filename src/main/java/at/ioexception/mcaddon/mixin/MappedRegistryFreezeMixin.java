package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.registry.RegistryEdits;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Leaves a registry `RegistryEdits` holds open to be frozen again by `RegistryEdits`.
 *
 * A client logging in builds its registry access on the network thread, which freezes every
 * built-in registry that reads as open. One opened by an add-on activation on the render thread
 * at that moment still has its tags bound, and freezing it throws and ends the login.
 */
@Mixin(MappedRegistry.class)
public abstract class MappedRegistryFreezeMixin {
    @Inject(method = "freeze", at = @At("HEAD"), cancellable = true)
    private void mcaddon$leaveOpenedRegistry(CallbackInfoReturnable<Registry<?>> info) {
        if (RegistryEdits.isOpen((Registry<?>) (Object) this)) info.setReturnValue((Registry<?>) (Object) this);
    }
}
