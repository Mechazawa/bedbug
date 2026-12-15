package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Gives each corner of a smoothly lit face the sky light Bedrock's mesher gives it
 * (`CornerSkyLight`). Sodium meshes the terrain whenever Iris draws, so its corner blend is where the
 * light a face's vertices carry is decided. Without Sodium nothing is applied.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.model.light.smooth.AoFaceData", remap = false)
public abstract class SodiumCornerLightMixin {
    //? if >=26 {
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "initLightData",
        at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
            target = "calculateCornerBrightness(IIIIZZZZ)I"), require = 0)
    private int mcaddon$bedrockCorner(int side, int otherSide, int diagonal, int front, boolean sideEmissive,
        boolean otherSideEmissive, boolean diagonalEmissive, boolean frontEmissive,
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<Integer> blend,
        @com.llamalad7.mixinextras.sugar.Local(argsOnly = true)
        net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess cache,
        @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) net.minecraft.core.BlockPos pos) {
        int blended = blend.call(side, otherSide, diagonal, front, sideEmissive, otherSideEmissive,
            diagonalEmissive, frontEmissive);
        int own = net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess.getLightmap(
            cache.get(pos.getX(), pos.getY(), pos.getZ()));
        return at.ioexception.mcaddon.client.render.CornerSkyLight.corner(blended, own, side, otherSide, diagonal,
            front);
    }
    //?}
}
