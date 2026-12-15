package at.ioexception.mcaddon.mixin;

//? if >=26 {
import at.ioexception.mcaddon.item.ItemLock;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Refuses a click that would take a locked stack where its lock does not let it go. The client runs
 * the same click as a prediction, so both sides refuse it.
 */
@Mixin(value = AbstractContainerMenu.class, priority = 900)
public abstract class ItemLockClickMixin {
    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void mcaddon$keepLocked(int slot, int button, ContainerInput input, Player player, CallbackInfo info) {
        if (ItemLock.refusesClick((AbstractContainerMenu) (Object) this, slot, button, input, player)) {
            info.cancel();
        }
    }
}
//?}
