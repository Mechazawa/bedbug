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
        float front = shade(cache.get(x, y, z));
        float e0 = shade(cache.get(x, y, z, faces[0]));
        float e1 = shade(cache.get(x, y, z, faces[1]));
        float e2 = shade(cache.get(x, y, z, faces[2]));
        float e3 = shade(cache.get(x, y, z, faces[3]));
        ao[0] = (e3 + e0 + shade(cache.get(x, y, z, faces[0], faces[3])) + front) * 0.25F;
        ao[1] = (e2 + e0 + shade(cache.get(x, y, z, faces[0], faces[2])) + front) * 0.25F;
        ao[2] = (e2 + e1 + shade(cache.get(x, y, z, faces[1], faces[2])) + front) * 0.25F;
        ao[3] = (e3 + e1 + shade(cache.get(x, y, z, faces[1], faces[3])) + front) * 0.25F;
    }

    private static float shade(int word) {
        return net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess.unpackAO(word);
    }
    //?}
}
