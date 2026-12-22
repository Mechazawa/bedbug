package at.ioexception.mcaddon.mixin;

//? if >=26 {
import at.ioexception.mcaddon.item.ItemLock;
import net.minecraft.client.Minecraft;
//? if >=26.4 {
/*import net.minecraft.client.gui.components.inventory.SlotWidget;
*///?}
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.stream.IntStream;

/**
 * The creative inventory runs its own clicks on the client and tells the server only what each slot
 * now holds, so a locked stack is kept here: it is not thrown, dropped outside the screen, dropped on
 * the bin or on the item list, and a picked item does not replace it in the hotbar. A shift click on
 * the bin, which empties the whole inventory, does nothing while the inventory holds a locked stack.
 */
@Mixin(CreativeModeInventoryScreen.class)
public abstract class ItemLockCreativeMixin {
    @Shadow
    @Final
    private static SimpleContainer CONTAINER;

    @Shadow
    private Slot destroyItemSlot;

    //? if >=26.4 {
    /*@Inject(method = "slotClicked", at = @At("HEAD"), cancellable = true)
    private void mcaddon$keepLocked(SlotWidget widget, int slotId, int button, ContainerInput input,
            CallbackInfo info) {
        if (mcaddon$refuses(widget == null ? null : widget.slot(), slotId, button, input)) info.cancel();
    }
    *///?} else {
    @Inject(method = "slotClicked", at = @At("HEAD"), cancellable = true)
    private void mcaddon$keepLocked(Slot slot, int slotId, int button, ContainerInput input, CallbackInfo info) {
        if (mcaddon$refuses(slot, slotId, button, input)) info.cancel();
    }
    //?}

    @Unique
    private boolean mcaddon$refuses(Slot slot, int slotId, int button, ContainerInput input) {
        Inventory inventory = Minecraft.getInstance().player.getInventory();
        boolean carriedLocked = ItemLock.tryFrom(((CreativeModeInventoryScreen) (Object) this).getMenu().getCarried())
            != null;
        if (slot == null || slotId == -999) return carriedLocked;
        if (slot == destroyItemSlot) {
            return carriedLocked || input == ContainerInput.QUICK_MOVE
                && IntStream.range(0, inventory.getContainerSize())
                    .anyMatch(index -> ItemLock.tryFrom(inventory.getItem(index)) != null);
        }
        if (input == ContainerInput.THROW && ItemLock.tryFrom(slot.getItem()) != null) return true;
        if (slot.container != CONTAINER) return false;

        ItemStack hotbar = button >= 0 && button < inventory.getContainerSize()
            ? inventory.getItem(button) : ItemStack.EMPTY;
        return carriedLocked || input == ContainerInput.SWAP && ItemLock.tryFrom(hotbar) != null;
    }
}
//?}
