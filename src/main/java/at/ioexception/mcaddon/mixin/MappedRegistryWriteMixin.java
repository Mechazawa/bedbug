package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.registry.RegistryEdits;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets the thread inside `RegistryEdits.adding` write into a frozen built-in registry, which stays
 * frozen to every other thread.
 */
@Mixin(MappedRegistry.class)
abstract class MappedRegistryWriteMixin {
    @Shadow private boolean frozen;

    @Inject(method = {"validateWrite()V", "validateWrite(Lnet/minecraft/resources/ResourceKey;)V"},
        at = @At("HEAD"), cancellable = true)
    private void mcaddon$allowRegistration(CallbackInfo info) {
        // An open registry never asks, which keeps `RegistryEdits` unloaded while the registries are built.
        if (frozen && RegistryEdits.writable((Registry<?>) (Object) this)) info.cancel();
    }
}
