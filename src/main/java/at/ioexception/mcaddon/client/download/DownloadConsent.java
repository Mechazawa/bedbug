package at.ioexception.mcaddon.client.download;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.render.VibrantOptions;
import at.ioexception.mcaddon.client.screen.DownloadConsentScreen;
import at.ioexception.mcaddon.client.screen.DownloadProgressScreen;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Asks the player before anything of Mojang's is downloaded, saying what, from where and why.
 *
 * The question comes once: on the first title screen with Iris installed, or when Vibrant Visuals is
 * first chosen. The answer sets the two download options, which the settings show and change, and
 * `config/mcaddon-downloads.json` records that it was asked. Turning an option on later asks again
 * for that download alone.
 */
public final class DownloadConsent {
    private static final Path ASKED = FabricLoader.getInstance().getConfigDir().resolve("mcaddon-downloads.json");

    private DownloadConsent() {
    }

    public static void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof TitleScreen && VibrantPack.irisLoaded() && !asked()) {
                client.execute(() -> ask(screen));
            }
        });
    }

    /** Asks about both downloads where the player was never asked, as Vibrant Visuals is chosen. */
    public static void onVibrantChosen() {
        if (!asked()) ask(Platform.currentScreen());
    }

    /** Asks about both downloads, or shows them where one runs, then shows `parent` again. */
    public static void ask(Screen parent) {
        Screen open = Platform.currentScreen();
        if (open instanceof DownloadConsentScreen || open instanceof DownloadProgressScreen) return;
        Platform.setScreen(MojangDownload.anyRunning() ? new DownloadProgressScreen(parent)
            : new DownloadConsentScreen(parent));
    }

    /**
     * Asks about one download the player turned on in the settings, and shows the downloads once agreed
     * to. While a download runs it shows the downloads at once.
     */
    static void askFor(MojangDownload download) {
        Screen back = Platform.currentScreen();
        if (MojangDownload.anyRunning()) {
            download.agree();
            Platform.setScreen(new DownloadProgressScreen(back));
            return;
        }
        Platform.setScreen(new ConfirmScreen(yes -> {
            if (yes) {
                download.agree();
            } else {
                download.decline();
            }
            save();
            Platform.setScreen(yes ? new DownloadProgressScreen(back) : back);
        }, Component.translatable("mcaddon.download.ask." + download.optionName + ".title"),
            Component.translatable("mcaddon.download.ask." + download.optionName + ".message"),
            Component.translatable("mcaddon.download.yes"), Component.translatable("mcaddon.download.notNow")));
    }

    /** Records the player's answer: which downloads they agreed to. */
    public static void answer(boolean visuals, boolean materials) {
        remember();
        if (visuals) {
            MojangDownload.VISUALS.agree();
        } else {
            MojangDownload.VISUALS.decline();
        }
        if (materials) {
            MojangDownload.MATERIALS.agree();
        } else {
            MojangDownload.MATERIALS.decline();
        }
        save();
    }

    public static boolean asked() {
        return Files.exists(ASKED);
    }

    /** Forgets that the player was asked, so the question comes again. */
    public static void forget() {
        try {
            Files.deleteIfExists(ASKED);
        } catch (IOException failed) {
            McAddon.LOGGER.warn("Could not delete {}: {}", ASKED, failed.toString());
        }
    }

    private static void remember() {
        try {
            Files.createDirectories(ASKED.getParent());
            Files.writeString(ASKED, "{\"asked\": true}\n");
        } catch (IOException failed) {
            McAddon.LOGGER.warn("Could not write {}: {}", ASKED, failed.toString());
        }
    }

    private static void save() {
        Minecraft.getInstance().options.save();
    }

    static void refreshOptions() {
        VibrantOptions.refreshScreen();
    }
}
