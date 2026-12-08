package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.WaterBiomes;
import at.ioexception.mcaddon.client.render.WaterTops;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells `WaterTops` and `WaterBiomes` of every block the client changes, which may move a column's
 * water surface and the height a cell's biome is read at.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelWaterMixin {
    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void mcaddon$readWaterAgain(CallbackInfo info, @Local(argsOnly = true) BlockPos pos) {
        WaterTops.changed(pos);
        WaterBiomes.changed(pos);
    }
}
