package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Gives each corner of a leaf face the occlusion Bedrock's mesher gives it (`LeafOcclusion`): the
 * diagonal block is always read. Sodium meshes the terrain whenever Iris draws. Without Sodium nothing
 * is applied.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.model.light.smooth.AoFaceData", remap = false)
public abstract class SodiumLeafOcclusionMixin {
    //? if >=26 {
    @org.spongepowered.asm.mixin.Shadow(remap = false)
    @org.spongepowered.asm.mixin.Final
    public float[] ao;

    @org.spongepowered.asm.mixin.injection.Inject(method = "initLightData",
        at = @org.spongepowered.asm.mixin.injection.At("TAIL"), require = 0)
    private void mcaddon$leafCorners(net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess cache,
        net.minecraft.core.BlockPos pos, net.minecraft.core.Direction direction, boolean offset,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfo info,
        @com.llamalad7.mixinextras.sugar.Local net.minecraft.core.Direction[] faces) {
        if (!at.ioexception.mcaddon.client.render.LeafOcclusion.appliesTo(cache.getLevel(), pos)) return;
        int x = pos.getX() + (offset ? direction.getStepX() : 0);
        int y = pos.getY() + (offset ? direction.getStepY() : 0);
        int z = pos.getZ() + (offset ? direction.getStepZ() : 0);
        net.minecraft.world.level.BlockGetter level = cache.getLevel();
        float front = shade(level, cache.get(x, y, z), x, y, z);
        float e0 = side(level, cache, x, y, z, faces[0]);
        float e1 = side(level, cache, x, y, z, faces[1]);
        float e2 = side(level, cache, x, y, z, faces[2]);
        float e3 = side(level, cache, x, y, z, faces[3]);
        ao[0] = (e3 + e0 + diagonal(level, cache, x, y, z, faces[0], faces[3]) + front) * 0.25F;
        ao[1] = (e2 + e0 + diagonal(level, cache, x, y, z, faces[0], faces[2]) + front) * 0.25F;
        ao[2] = (e2 + e1 + diagonal(level, cache, x, y, z, faces[1], faces[2]) + front) * 0.25F;
        ao[3] = (e3 + e1 + diagonal(level, cache, x, y, z, faces[1], faces[3]) + front) * 0.25F;
    }

    private static float side(net.minecraft.world.level.BlockGetter level,
        net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess cache, int x, int y, int z,
        net.minecraft.core.Direction side) {
        return shade(level, cache.get(x, y, z, side),
            x + side.getStepX(), y + side.getStepY(), z + side.getStepZ());
    }

    private static float diagonal(net.minecraft.world.level.BlockGetter level,
        net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess cache, int x, int y, int z,
        net.minecraft.core.Direction first, net.minecraft.core.Direction second) {
        return shade(level, cache.get(x, y, z, first, second), x + first.getStepX() + second.getStepX(),
            y + first.getStepY() + second.getStepY(), z + first.getStepZ() + second.getStepZ());
    }

    // Java's occlusion counts a block of full collision; of those a block that renders solid counts
    // without reading its state again, and any other (a leaf, ice) is asked of `LeafOcclusion`.
    private static float shade(net.minecraft.world.level.BlockGetter level, int word, int x, int y, int z) {
        float ao = net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess.unpackAO(word);
        if (ao >= 1 || net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess.unpackFO(word)) return ao;
        return at.ioexception.mcaddon.client.render.LeafOcclusion.counts(
            level.getBlockState(new net.minecraft.core.BlockPos(x, y, z))) ? ao : 1;
    }
    //?}
}
