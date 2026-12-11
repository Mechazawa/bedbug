package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.screen.DownloadProgressScreen;
import at.ioexception.mcaddon.mixin.OptionsSubScreenAccessor;
import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Every Vibrant Visuals option in the order the settings screens list it, in the groups Sodium's page
 * shows: the mode and preferences, Bedrock's quality settings, and the advanced parts.
 */
public final class VibrantOptions {
    public static final String TITLE = "options.mcaddon.vibrantVisuals";
    public static final String USE_PACK = "options.mcaddon.useVibrantPack";
    public static final String RETRY_DOWNLOADS = "options.mcaddon.retryDownloads";

    public record Row<T>(OptionInstance<T> option, String name, T initial, PackNeed need) {
        public String key() {
            return "options.mcaddon." + name;
        }

        public Component tooltip() {
            if (option == GraphicsMode.OPTION) return GraphicsMode.describe();
            return Arrays.stream(MojangDownload.values()).filter(download -> download.option == option).findFirst()
                .map(MojangDownload::describe).orElseGet(() -> need.describe(key()));
        }

        /** The name `options.txt` saves the option under. */
        public String saved() {
            return "mcaddon." + name;
        }

        /** The path of the option's identifier on Sodium's page. */
        public String sodiumPath() {
            return name.replaceAll("([A-Z])", "_$1").toLowerCase(Locale.ROOT);
        }
    }

    public record Group(String key, List<Row<?>> rows) {
    }

    public static final List<Group> GROUPS = List.of(
        new Group("options.mcaddon.group.mode", List.of(
            new Row<>(GraphicsMode.OPTION, "graphicsMode", GraphicsMode.CLASSIC, PackNeed.NONE),
            new Row<>(VibrantPreferences.OPTION, "preferences", VibrantPreferences.VISUALS, PackNeed.NONE))),
        new Group("options.mcaddon.group.quality", List.of(
            new Row<>(ShadowQuality.OPTION, "shadowQuality", ShadowQuality.ULTRA, PackNeed.VIBRANT_PACK),
            new Row<>(BlockLightQuality.OPTION, "blockLightQuality", BlockLightQuality.STANDARD,
                PackNeed.VIBRANT_PACK),
            new Row<>(VolumetricFogQuality.OPTION, "volumetricFogQuality", VolumetricFogQuality.ULTRA,
                PackNeed.VIBRANT_PACK),
            new Row<>(Reflections.OPTION, "reflections", Reflections.ULTRA, PackNeed.VIBRANT_PACK))),
        new Group("options.mcaddon.group.advanced", Stream.<Row<?>>concat(
            Arrays.stream(VibrantPart.values()).map(part -> new Row<>(part.option, part.optionName, true,
                part.need)),
            Stream.of(new Row<>(ShadowTexels.OPTION, "shadowTexels", ShadowTexels.SIXTEEN, PackNeed.VIBRANT_PACK),
                new Row<>(ShadowTexels.OVERRIDE, "overrideShadowTexels", false, PackNeed.VIBRANT_PACK),
                new Row<>(MojangDownload.VISUALS.option, MojangDownload.VISUALS.optionName, false, PackNeed.NONE),
                new Row<>(MojangDownload.MATERIALS.option, MojangDownload.MATERIALS.optionName, false,
                    PackNeed.NONE))).toList()));

    private VibrantOptions() {
    }

    public static Stream<Row<?>> rows() {
        return GROUPS.stream().flatMap(group -> group.rows().stream());
    }

    /** What the option needs to show anything; nothing for an option not listed here. */
    public static PackNeed needOf(OptionInstance<?> option) {
        return rows().filter(row -> row.option() == option).findFirst().map(Row::need).orElse(PackNeed.NONE);
    }

    /**
     * Lists the options under a heading of their own, two to a line, after a button switching Iris to
     * the Bedbug Vibrant shader pack where Iris draws with another or none.
     */
    public static void addTo(OptionsList list) {
        list.addHeader(Component.translatable(TITLE));
        if (VibrantPack.irisLoaded() && !VibrantPack.chosen()) {
            list.addSmall(List.of(Button.builder(Component.translatable(USE_PACK), button -> {
                IrisPackSwitch.use();
                button.active = !VibrantPack.chosen();
            }).build()));
        }
        if (Arrays.stream(MojangDownload.values()).anyMatch(MojangDownload::failed)) {
            list.addSmall(List.of(Button.builder(Component.translatable(RETRY_DOWNLOADS), button -> {
                Arrays.stream(MojangDownload.values()).filter(MojangDownload::failed).forEach(MojangDownload::start);
                Platform.setScreen(new DownloadProgressScreen(Platform.currentScreen()));
            }).build()));
        }
        list.addSmall(rows().map(Row::option).toArray(OptionInstance<?>[]::new));
    }

    /**
     * Shows on the options screen open the values now chosen, after a preset set the qualities or a
     * quality made the preset Custom, and which options can show anything now.
     */
    public static void refreshScreen() {
        if (!(Platform.currentScreen() instanceof OptionsSubScreen screen)) return;
        OptionsList list = ((OptionsSubScreenAccessor) screen).mcaddon$list();
        if (list == null) return;
        rows().forEach(row -> {
            list.resetOption(row.option());
            AbstractWidget widget = list.findOption(row.option());
            if (widget == null) return;
            widget.active = row.need().met();
            widget.setTooltip(Tooltip.create(row.tooltip()));
        });
    }
}
