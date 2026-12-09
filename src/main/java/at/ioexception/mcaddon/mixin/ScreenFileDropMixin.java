package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.AddonInstall;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;
import java.util.List;

/** Files dropped onto the title screen or the world list are read as add-ons to install. */
@Mixin(Screen.class)
public abstract class ScreenFileDropMixin {
    @Inject(method = "onFilesDrop", at = @At("HEAD"))
    private void mcaddon$installAddons(List<Path> files, CallbackInfo info) {
        Screen screen = (Screen) (Object) this;
        if (screen instanceof TitleScreen || screen instanceof SelectWorldScreen) AddonInstall.drop(screen, files);
    }
}
