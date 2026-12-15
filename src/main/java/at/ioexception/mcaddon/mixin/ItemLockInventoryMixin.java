package at.ioexception.mcaddon.mixin;

//? if >=26 {
import at.ioexception.mcaddon.item.ItemLock;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashMap;
import java.util.Map;

/**
 * The drop key takes nothing from a locked hotbar slot, and death leaves every stack kept on death
 * where it was. Both the client's drop and the server's go through `removeFromSelected`.
 */
@Mixin(Inventory.class)
public abstract class ItemLockInventoryMixin {
    @Unique
    private final Map<Integer, ItemStack> keptOnDeath = new HashMap<>();

    @Shadow
    public abstract ItemStack getSelectedItem();

    @Shadow
    public abstract int getContainerSize();

    @Shadow
    public abstract ItemStack getItem(int slot);

    @Shadow
    public abstract void setItem(int slot, ItemStack stack);

    @Inject(method = "removeFromSelected", at = @At("HEAD"), cancellable = true)
    private void mcaddon$keepLocked(boolean all, CallbackInfoReturnable<ItemStack> info) {
        if (ItemLock.tryFrom(getSelectedItem()) != null) info.setReturnValue(ItemStack.EMPTY);
    }

    @Inject(method = "dropAll", at = @At("HEAD"))
    private void mcaddon$setKeptAside(CallbackInfo info) {
        for (int slot = 0; slot < getContainerSize(); slot++) {
            ItemStack stack = getItem(slot);
            if (stack.isEmpty() || !ItemLock.keptOnDeath(stack)) continue;
            keptOnDeath.put(slot, stack);
            setItem(slot, ItemStack.EMPTY);
        }
    }

    @Inject(method = "dropAll", at = @At("RETURN"))
    private void mcaddon$putKeptBack(CallbackInfo info) {
        keptOnDeath.forEach(this::setItem);
        keptOnDeath.clear();
    }
}
//?}
