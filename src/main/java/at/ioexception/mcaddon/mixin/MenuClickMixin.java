package at.ioexception.mcaddon.mixin;

//? if >=26 {
import at.ioexception.mcaddon.server.MenuEvents;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells a pack's script what a click in a menu did to the player's cursor, and which shift click
 * took a crafted result.
 *
 * `clicked` is the one entry for a click on the server, and runs once even where a drag over one slot
 * clicks again from inside, so the cursor is compared across it.
 */
@Mixin(AbstractContainerMenu.class)
public abstract class MenuClickMixin {
    @Unique
    private ItemStack cursorBefore = ItemStack.EMPTY;

    @Inject(method = "clicked", at = @At("HEAD"))
    private void mcaddon$beforeClick(int slot, int button, ContainerInput input, Player player, CallbackInfo info) {
        if (player instanceof ServerPlayer) {
            cursorBefore = ((AbstractContainerMenu) (Object) this).getCarried().copy();
        }
    }

    @Inject(method = "clicked", at = @At("RETURN"))
    private void mcaddon$afterClick(int slot, int button, ContainerInput input, Player player, CallbackInfo info) {
        if (!(player instanceof ServerPlayer)) return;
        MenuEvents.cursorMoved(player, slot, input, cursorBefore,
            ((AbstractContainerMenu) (Object) this).getCarried());
        cursorBefore = ItemStack.EMPTY;
    }

    @WrapOperation(method = "doClick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/"
        + "AbstractContainerMenu;quickMoveStack(Lnet/minecraft/world/entity/player/Player;I)"
        + "Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack mcaddon$quickMoved(AbstractContainerMenu menu, Player player, int index,
        Operation<ItemStack> original) {
        return MenuEvents.quickMoved(player, menu, index, () -> original.call(menu, player, index));
    }
}
//?}
