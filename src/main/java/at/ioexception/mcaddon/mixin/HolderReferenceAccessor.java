package at.ioexception.mcaddon.mixin;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The registry a reference belongs to, which answers for the other entries of that registry. */
@Mixin(Holder.Reference.class)
public interface HolderReferenceAccessor<T> {
    @Accessor("owner")
    HolderOwner<T> mcaddon$owner();
}
