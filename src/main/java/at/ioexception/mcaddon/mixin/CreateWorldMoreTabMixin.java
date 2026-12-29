package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.platform.PlatformClient;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.tabs.GridLayoutTab;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Puts an Add-Ons button under Data Packs on Create World's More tab. */
@Mixin(targets = "net.minecraft.client.gui.screens.worldselection.CreateWorldScreen$MoreTab")
public abstract class CreateWorldMoreTabMixin extends GridLayoutTab {
    private static final int BUTTON_WIDTH = 210;

    //? if >=26.4 {
    /*private CreateWorldMoreTabMixin() {
    }
    *///?} else {
    private CreateWorldMoreTabMixin(Component title) {
        super(title);
    }
    //?}

    @Inject(method = "<init>", at = @At("RETURN"))
    private void mcaddon$addAddons(CallbackInfo info) {
        // The tab lays its buttons out one to a row.
        int[] rows = {0};
        layout.visitChildren(child -> rows[0]++);
        layout.addChild(Button.builder(Component.translatable("mcaddon.addons.button"), button -> {
            if (PlatformClient.currentScreen() instanceof CreateWorldScreen screen) {
                PlatformClient.setScreen(AddonsScreen.forNewWorld(screen));
            }
        }).width(BUTTON_WIDTH).build(), rows[0], 0);
    }
}
