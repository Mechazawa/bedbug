package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.PaperDoll;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.OptionInstance;
import org.apache.commons.lang3.ArrayUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
//? if >=26 {
import at.ioexception.mcaddon.client.render.VibrantOptions;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//?}

/**
 * Lists the paper doll with the video settings' preferences, and the Vibrant Visuals options under a
 * heading of their own.
 */
//? if >=1.21 {
@Mixin(net.minecraft.client.gui.screens.options.VideoSettingsScreen.class)
//?} else {
/*@Mixin(net.minecraft.client.gui.screens.VideoSettingsScreen.class)
*///?}
public abstract class VideoSettingsScreenMixin {
    //? if >=26 {
    @ModifyReturnValue(method = "preferenceOptions", at = @At("RETURN"))
    //?} else {
    /*@ModifyReturnValue(method = "options", at = @At("RETURN"))
    *///?}
    private static OptionInstance<?>[] mcaddon$addPaperDoll(OptionInstance<?>[] options) {
        return ArrayUtils.add(options, PaperDoll.OPTION);
    }

    //? if >=26 {
    @Inject(method = "addOptions", at = @At("TAIL"))
    private void mcaddon$addVibrantVisuals(CallbackInfo info) {
        VibrantOptions.addTo(((OptionsSubScreenAccessor) this).mcaddon$list());
    }
    //?}
}
