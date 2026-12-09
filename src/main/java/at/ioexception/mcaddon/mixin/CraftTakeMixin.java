package at.ioexception.mcaddon.mixin;

//? if >=26 {
import at.ioexception.mcaddon.server.MenuEvents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A crafted result taken out of a recipe menu, which a pack's script hears as `playerCraftRecipe`.
 *
 * Each recipe menu takes its result in a method of its own: the crafting grids in `ResultSlot`, the
 * smithing table in the menu, and the stonecutter in a slot of its own that ends in `Slot.onTake`.
 */
@Mixin({Slot.class, ResultSlot.class, SmithingMenu.class})
public abstract class CraftTakeMixin {
    @Inject(method = "onTake", at = @At("HEAD"))
    private void mcaddon$taken(Player player, ItemStack carried, CallbackInfo info) {
        MenuEvents.taken(player, this, carried);
    }
}
//?}
