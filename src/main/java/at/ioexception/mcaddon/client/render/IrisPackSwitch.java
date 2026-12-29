package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.client.integration.IrisIntegration;
import at.ioexception.mcaddon.platform.PlatformClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Chooses the Bedbug Vibrant shader pack in Iris for Vibrant Visuals, and puts back what Iris drew
 * with before once the graphics mode is Classic again. A pack the player chose stays until they agree
 * to the switch. What Iris drew with before is kept in a file of its own, so a restart in between still
 * puts it back.
 */
public final class IrisPackSwitch {
    private static final Path SAVED = FabricLoader.getInstance().getConfigDir().resolve("mcaddon-shader-pack.txt");
    private static final SystemToast.SystemToastId REMINDER = new SystemToast.SystemToastId(10000L);

    private static boolean reminded;

    private IrisPackSwitch() {
    }

    /**
     * Switches Iris to Bedbug Vibrant as Vibrant Visuals is chosen: at once where Iris draws with no
     * pack, and after asking where it draws with another.
     */
    static void offer() {
        if (!VibrantPack.irisLoaded() || VibrantPack.chosen()) return;
        Optional<String> other = IrisIntegration.shadersEnabled() ? IrisIntegration.chosenPack() : Optional.empty();
        if (other.isEmpty()) {
            use();
            return;
        }
        Screen back = PlatformClient.currentScreen();
        PlatformClient.setScreen(new ConfirmScreen(yes -> {
            PlatformClient.setScreen(back);
            if (yes) use();
        }, Component.translatable("mcaddon.shaderPack.switch.title"),
            Component.translatable("mcaddon.shaderPack.switch.message", other.get()),
            Component.translatable("mcaddon.shaderPack.switch.yes"),
            Component.translatable("mcaddon.shaderPack.switch.no")));
    }

    /** Has Iris draw with Bedbug Vibrant, keeping what it drew with before where nothing is kept yet. */
    public static void use() {
        if (!VibrantPack.irisLoaded() || VibrantPack.chosen()) return;
        if (!Files.exists(SAVED)) {
            write(List.of(String.valueOf(IrisIntegration.shadersEnabled()),
                IrisIntegration.chosenPack().orElse("")));
        }
        IrisIntegration.choose(Optional.of(VibrantPack.NAME), true);
        VibrantOptions.refreshScreen();
    }

    /**
     * Puts back what Iris drew with before {@link #use} switched it, while Iris still has Bedbug Vibrant
     * chosen.
     */
    static void giveBack() {
        if (!VibrantPack.irisLoaded() || !Files.exists(SAVED)) return;
        List<String> before = read();
        delete();
        if (!VibrantPack.chosen() || before.size() < 2) return;
        IrisIntegration.choose(Optional.of(before.get(1)).filter(name -> !name.isEmpty()),
            Boolean.parseBoolean(before.get(0)));
        VibrantOptions.refreshScreen();
    }

    /**
     * Tells the player once a game, in a world, that Vibrant Visuals is chosen and Iris draws with
     * another pack or none.
     */
    public static void remind(Minecraft client) {
        if (reminded || client.level == null || !VibrantPack.irisLoaded() || !GraphicsMode.vibrant()
            || VibrantPack.chosen()) {
            return;
        }
        reminded = true;
        SystemToast.add(PlatformClient.toasts(client), REMINDER,
            Component.translatable("mcaddon.shaderPack.reminder.title"),
            Component.translatable("mcaddon.shaderPack.reminder.message"));
    }

    private static List<String> read() {
        try {
            return Files.readAllLines(SAVED);
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    private static void write(List<String> lines) {
        try {
            Files.createDirectories(SAVED.getParent());
            Files.write(SAVED, lines);
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    private static void delete() {
        try {
            Files.deleteIfExists(SAVED);
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }
}
