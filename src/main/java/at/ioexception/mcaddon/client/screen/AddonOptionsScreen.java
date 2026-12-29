package at.ioexception.mcaddon.client.screen;

//? if >=26 {
import at.ioexception.mcaddon.client.render.PaperDoll;
import at.ioexception.mcaddon.client.render.VibrantOptions;
import at.ioexception.mcaddon.platform.PlatformClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * The paper doll and the Vibrant Visuals options on a screen of their own, for Mod Menu to open, with
 * the way on to the list of add-ons.
 */
public final class AddonOptionsScreen extends OptionsSubScreen {
    public AddonOptionsScreen(Screen parent) {
        super(parent, Minecraft.getInstance().options, Component.translatable("options.mcaddon.title"));
    }

    @Override
    protected void addOptions() {
        list.addHeader(Component.translatable("options.mcaddon.group.display"));
        list.addBig(PaperDoll.OPTION);
        list.addSmall(List.of(Button.builder(Component.translatable("mcaddon.addons.button"),
            button -> PlatformClient.setScreen(AddonsScreen.of(this))).build()));
        VibrantOptions.addTo(list);
    }
}
//?}
