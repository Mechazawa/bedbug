package at.ioexception.mcaddon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.fabricmc.loader.api.FabricLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Tells Iris which sampler object the game binds to a texture unit.
 *
 * Iris skips `glBindSampler(unit, 0)` where its own record already says nothing is bound, and the
 * game's command encoder binds its samplers without telling it. The game's sampler then stays on the
 * unit under Iris's programs: a mipmapped filter on a texture with no mipmaps makes an integer image
 * incomplete, which Mesa reads as its empty fallback, and a float texture is filtered as the game's
 * sampler says rather than as the pack asked.
 */
@Pseudo
//? if >=26.3 {
/*@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlCommandEncoder")
*///?} else {
@Mixin(targets = "com.mojang.blaze3d.opengl.GlCommandEncoder")
//?}
public abstract class SamplerBindingMixin {
    private static final boolean IRIS = FabricLoader.getInstance().isModLoaded("iris");

    //? if >=26.3 {
    /*@WrapOperation(method = "setupDraw", require = 1,
    *///?} else {
    @WrapOperation(method = "trySetup", require = 1,
    //?}
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL33C;glBindSampler(II)V", remap = false))
    private void mcaddon$tellIris(int unit, int sampler, Operation<Void> original) {
        original.call(unit, sampler);
        if (!IRIS) return;
        int[] record = IrisSamplerRecordAccessor.mcaddon$samplers();
        if (record != null && unit < record.length) record[unit] = sampler;
    }
}
