package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.registry.ActiveAddons;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.HolderLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Leaves a dormant add-on's entity types, blocks and items out of every lookup the game filters by
 * its enabled features. The command arguments read ids through such a lookup on the server and on
 * the client, so a dormant id is neither suggested nor accepted, and is refused with the game's own
 * unknown item, block or entity error.
 */
@Mixin(HolderLookup.RegistryLookup.class)
public interface DormantLookupMixin {
    @ModifyReturnValue(method = "filterFeatures", at = @At("RETURN"))
    private HolderLookup.RegistryLookup<?> mcaddon$withoutDormant(HolderLookup.RegistryLookup<?> filtered) {
        return ActiveAddons.withoutDormant(filtered);
    }
}
