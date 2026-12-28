package at.ioexception.mcaddon.mixin;

import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/** What a screen draws, in order, widgets included, and building its widgets again. */
@Mixin(Screen.class)
public interface ScreenAccessor {
    @Accessor("renderables")
    List<Renderable> mcaddon$renderables();

    @Invoker("rebuildWidgets")
    void mcaddon$rebuildWidgets();
}
