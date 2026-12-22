package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.VibrantOptions;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Greys out the button of a Vibrant Visuals option that cannot show anything now, on every options screen. */
@Mixin(OptionInstance.class)
public abstract class OptionButtonMixin {
    //? if >=26.2 {
    @Unique
    private static final String LISTENER = "Lnet/minecraft/client/OptionInstance$ValueUpdateListener;";
    //?} else {
    /*@Unique
    private static final String LISTENER = "Ljava/util/function/Consumer;";
    *///?}

    @ModifyReturnValue(method = "createButton(Lnet/minecraft/client/Options;III" + LISTENER + ")"
        + "Lnet/minecraft/client/gui/components/AbstractWidget;", at = @At("RETURN"))
    private AbstractWidget mcaddon$greyOut(AbstractWidget button) {
        if (!VibrantOptions.needOf((OptionInstance<?>) (Object) this).met()) button.active = false;
        return button;
    }
}
