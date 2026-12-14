package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.UnderwaterLight;
import at.ioexception.mcaddon.client.render.WaterBiomes;
import at.ioexception.mcaddon.client.render.WaterLight;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells `WaterBiomes` of every block the client changes, which may move the height a cell's biome is
 * read at, and `WaterLight` and `UnderwaterLight` of the sections around every block it changes and
 * every section it meshes again, which it does when the light in the section changes.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelWaterMixin {
    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void mcaddon$readWaterAgain(CallbackInfo info, @Local(argsOnly = true) BlockPos pos) {
        WaterBiomes.changed(pos);
        mcaddon$readLightAgain(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4, info);
    }

    @Inject(method = "setSectionDirtyWithNeighbors", at = @At("HEAD"))
    private void mcaddon$readLightAgain(int x, int y, int z, CallbackInfo info) {
        UnderwaterLight.changed(x, y, z);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) WaterLight.changed(x + dx, y + dy, z + dz);
            }
        }
    }

    @Inject(method = "setSectionRangeDirty", at = @At("HEAD"))
    private void mcaddon$readLightRangeAgain(int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
        CallbackInfo info) {
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    WaterLight.changed(x, y, z);
                    UnderwaterLight.changed(x, y, z);
                }
            }
        }
    }
}
