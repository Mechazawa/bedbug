package at.ioexception.mcaddon.mixin;

//? if >=26 {
import at.ioexception.mcaddon.item.ItemLock;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.stream.IntStream;

/**
 * A respawned player gets back every stack kept on death, in the slot it was in. Where the game
 * already carried the inventory over, the slot is full and nothing is copied twice.
 */
@Mixin(ServerPlayer.class)
public abstract class ItemLockRespawnMixin {
    @Inject(method = "restoreFrom", at = @At("TAIL"))
    private void mcaddon$bringKeptBack(ServerPlayer old, boolean restoreAll, CallbackInfo info) {
        Inventory from = old.getInventory();
        Inventory into = ((ServerPlayer) (Object) this).getInventory();
        IntStream.range(0, from.getContainerSize())
            .filter(slot -> into.getItem(slot).isEmpty() && ItemLock.keptOnDeath(from.getItem(slot)))
            .forEach(slot -> into.setItem(slot, from.getItem(slot).copy()));
    }
}
//?}
