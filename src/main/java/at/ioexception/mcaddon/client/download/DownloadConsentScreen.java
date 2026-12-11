package at.ioexception.mcaddon.client.download;

import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The question {@link DownloadConsent} asks: Java's confirmation screen with three answers, all of
 * Mojang's files, only the small part, or nothing now. Escape is nothing now.
 */
public final class DownloadConsentScreen extends ConfirmScreen {
    public static final String DOWNLOAD = "mcaddon.download.yes";
    public static final String VISUALS_ONLY = "mcaddon.download.visualsOnly";
    public static final String NOT_NOW = "mcaddon.download.notNow";

    private final Screen parent;

    DownloadConsentScreen(Screen parent) {
        super(DownloadConsentScreen::escaped, Component.translatable("mcaddon.download.ask.title"),
            Component.translatable("mcaddon.download.ask.message"));
        this.parent = parent;
    }

    @Override
    protected void addButtons(LinearLayout row) {
        row.addChild(Button.builder(Component.translatable(DOWNLOAD), button -> answer(true, true)).width(100).build());
        row.addChild(Button.builder(Component.translatable(VISUALS_ONLY), button -> answer(true, false))
            .width(100).build());
        row.addChild(Button.builder(Component.translatable(NOT_NOW), button -> answer(false, false))
            .width(100).build());
    }

    /** The answer Java's confirmation screen gives on Escape, which is nothing now. */
    private static void escaped(boolean ignored) {
        if (Platform.currentScreen() instanceof DownloadConsentScreen screen) screen.answer(false, false);
    }

    private void answer(boolean visuals, boolean materials) {
        Platform.setScreen(parent);
        DownloadConsent.answer(visuals, materials);
    }
}
