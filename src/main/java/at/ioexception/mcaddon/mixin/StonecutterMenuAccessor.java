package at.ioexception.mcaddon.mixin;

import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.StonecutterMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The stonecutter a stonecutter menu was opened at, which a script names in its crafting event. */
@Mixin(StonecutterMenu.class)
public interface StonecutterMenuAccessor {
    @Accessor("access")
    ContainerLevelAccess mcaddon$access();
}
