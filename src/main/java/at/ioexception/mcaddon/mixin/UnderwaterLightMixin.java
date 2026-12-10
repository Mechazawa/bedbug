package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Raises the sky light Java gives a position in water to the light above its run of water, while the
 * Water option is on. Every block and fluid face Java and Sodium mesh takes its light through here.
 */
@Pseudo
//? if >=26.2 {
@Mixin(targets = "net.minecraft.util.LightCoordsUtil")
//?} else {
/*@Mixin(targets = "net.minecraft.client.renderer.LevelRenderer")
*///?}
public abstract class UnderwaterLightMixin {
    //? if >=26.2 {
    private static final String GETTER = "Lnet/minecraft/util/LightCoordsUtil$BrightnessGetter;";
    //?} else {
    /*private static final String GETTER = "Lnet/minecraft/client/renderer/LevelRenderer$BrightnessGetter;";
    *///?}

    //? if >=26 {
    @com.llamalad7.mixinextras.injector.ModifyReturnValue(
        method = "getLightCoords(" + GETTER + "Lnet/minecraft/world/level/BlockAndLightGetter;"
            + "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)I",
        at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private static int mcaddon$liftUnderwater(int packed,
        @com.llamalad7.mixinextras.sugar.Local(argsOnly = true)
        net.minecraft.world.level.block.state.BlockState state,
        @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.core.BlockPos pos) {
        return at.ioexception.mcaddon.client.render.UnderwaterLight.lift(packed, state, pos);
    }
    //?}
}
