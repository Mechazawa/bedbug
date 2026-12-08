package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.UnderwaterLight;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lights an entity in water as the terrain around it is lit (`UnderwaterLightMixin`). */
@Mixin(EntityRenderer.class)
public abstract class UnderwaterEntityLightMixin {
    @ModifyReturnValue(method = "getPackedLightCoords", at = @At("RETURN"))
    private int mcaddon$liftUnderwater(int packed, Entity entity, float partialTick) {
        BlockPos pos = BlockPos.containing(entity.getLightProbePosition(partialTick));
        return UnderwaterLight.lift(packed, entity.level().getBlockState(pos), pos);
    }
}
