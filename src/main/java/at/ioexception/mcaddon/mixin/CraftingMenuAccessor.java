package at.ioexception.mcaddon.mixin;

import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The crafting table a crafting menu was opened at, which a script names in its crafting event. */
@Mixin(CraftingMenu.class)
public interface CraftingMenuAccessor {
    @Accessor("access")
    ContainerLevelAccess mcaddon$access();
}
