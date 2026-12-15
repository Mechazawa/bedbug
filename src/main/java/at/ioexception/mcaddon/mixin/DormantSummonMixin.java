package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.registry.ActiveAddons;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A dormant add-on's entity type cannot be summoned. Java's summon suggestions list the registry's
 * summonable types without a lookup, and the natural spawner asks the same question.
 */
@Mixin(EntityType.class)
public abstract class DormantSummonMixin {
    @ModifyReturnValue(method = "canSummon", at = @At("RETURN"))
    private boolean mcaddon$unlessDormant(boolean summonable) {
        return summonable && !ActiveAddons.isDormant(Registries.ENTITY_TYPE,
            BuiltInRegistries.ENTITY_TYPE.getKey((EntityType<?>) (Object) this));
    }
}
