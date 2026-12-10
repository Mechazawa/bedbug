package at.ioexception.mcaddon.mixin;

import com.mojang.brigadier.CommandDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The tree a built command set reads lines against and suggests from, from 26.4, when the game keeps
 * no tree of its own once it has converted it into these.
 */
@Pseudo
@Mixin(targets = "net.minecraft.commands.CommandBox")
public interface CommandBoxAccessor {
    @Accessor("dispatcher")
    CommandDispatcher<?> mcaddon$dispatcher();
}
