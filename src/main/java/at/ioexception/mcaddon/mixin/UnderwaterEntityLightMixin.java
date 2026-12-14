package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.UnderwaterLight;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Lights an entity in water as the terrain around it is lit (`UnderwaterLightMixin`). The sky light is
 * raised where it is read and not at the return, which Entity Texture Features cancels with a light it
 * works out from the value it is handed.
 */
@Mixin(EntityRenderer.class)
public abstract class UnderwaterEntityLightMixin {
    @ModifyExpressionValue(method = "getPackedLightCoords", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;getSkyLightLevel"
            + "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;)I"))
    private int mcaddon$liftUnderwater(int sky, @Local(argsOnly = true) Entity entity, @Local BlockPos pos) {
        return UnderwaterLight.liftSky(sky, entity.level().getBlockState(pos), pos);
    }
}
