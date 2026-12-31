package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ShadowStyle;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.screen.DownloadProgressScreen;
import at.ioexception.mcaddon.mixin.OptionsSubScreenAccessor;
import at.ioexception.mcaddon.platform.PlatformClient;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

import java.nio.FloatBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Every Vibrant Visuals option in the order the settings screens list it, in the groups they head:
 * the mode and preferences, Bedrock's quality settings, and the advanced parts.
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
                .map(download -> need.describe(download.describe())).orElseGet(() -> need.describe(key()));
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
            new Row<>(VibrantPreferences.OPTION, "preferences", VibrantPreferences.VISUALS,
                PackNeed.VIBRANT_MODE))),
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
                new Row<>(MojangDownload.VISUALS.option, MojangDownload.VISUALS.optionName, false,
                    PackNeed.VIBRANT_MODE),
                new Row<>(MojangDownload.MATERIALS.option, MojangDownload.MATERIALS.optionName, false,
                    PackNeed.VIBRANT_MODE))).toList()));

    /** The options whose label and longest value do not fit half a line of Java's options list. */
    private static final Set<OptionInstance<?>> WIDE = Set.of(GraphicsMode.OPTION, ShadowTexels.OVERRIDE,
        MojangDownload.VISUALS.option, MojangDownload.MATERIALS.option);

    /** What the last list was built with besides the options. */
    private static Extras extras = new Extras(false, false, null);

    /**
     * What the list shows besides the options: Use Bedbug Vibrant, Retry Downloads, and the line over
     * the quality settings saying what greys them out, or null for none.
     */
    private record Extras(boolean usePack, boolean retry, Component missing) {
        static Extras now() {
            return new Extras(VibrantPack.irisLoaded() && !VibrantPack.chosen(), MojangDownload.anyFailed(),
                PackNeed.VIBRANT_PACK.missingForGroup());
        }
    }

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
     * Lists the options under a heading of their own. The quality settings and the advanced parts have
     * headings of their own. Under the mode and preferences is a button switching Iris to the Bedbug
     * Vibrant shader pack where Iris draws with another or none, and over the quality settings a line
     * saying what they need while they are greyed out for want of the pack. Retry Downloads ends the
     * advanced parts after a download failed. Options sit two to a line, except one whose label does
     * not fit half a line and one left over at the end of its group, which take a line of their own.
     */
    public static void addTo(OptionsList list) {
        list.addHeader(Component.translatable(TITLE));
        extras = Extras.now();
        for (Group group : GROUPS) {
            if (group != GROUPS.getFirst()) list.addHeader(Component.translatable(group.key()));
            if (group == GROUPS.get(1) && extras.missing() != null) list.addHeader(extras.missing());
            OptionInstance<?> waiting = null;
            for (Row<?> row : group.rows()) {
                if (WIDE.contains(row.option())) {
                    if (waiting != null) list.addBig(waiting);
                    waiting = null;
                    list.addBig(row.option());
                } else if (waiting == null) {
                    waiting = row.option();
                } else {
                    list.addSmall(waiting, row.option());
                    waiting = null;
                }
            }
            if (waiting != null) list.addBig(waiting);
            if (group == GROUPS.getFirst() && extras.usePack()) {
                list.addSmall(List.of(Button.builder(Component.translatable(USE_PACK), button -> {
                    IrisPackSwitch.use();
                    button.active = !VibrantPack.chosen();
                }).build()));
            }
        }
        if (extras.retry()) {
            list.addSmall(List.of(Button.builder(Component.translatable(RETRY_DOWNLOADS),
                button -> DownloadProgressScreen.retryFailed(PlatformClient.currentScreen())).build()));
        }
    }

    /**
     * Shows on the options screen open the values now chosen, after a preset set the qualities or a
     * quality made the preset Custom, and which options can show anything now. Where Use Bedbug
     * Vibrant, Retry Downloads or the line over the quality settings should come or go, the screen is
     * built again.
     */
    public static void refreshScreen() {
        if (!(PlatformClient.currentScreen() instanceof OptionsSubScreen screen)) return;
        OptionsList list = ((OptionsSubScreenAccessor) screen).mcaddon$list();
        if (list == null) return;
        rows().forEach(row -> {
            list.resetOption(row.option());
            AbstractWidget widget = list.findOption(row.option());
            if (widget == null) return;
            widget.active = row.need().met();
            widget.setTooltip(Tooltip.create(row.tooltip()));
        });
        if (!Extras.now().equals(extras) && rows().anyMatch(row -> list.findOption(row.option()) != null)) {
            // Built again after the click or the download that changed them has finished with the old list.
            PlatformClient.schedule(() -> {
                if (PlatformClient.currentScreen() == screen && !Extras.now().equals(extras)) {
                    ((at.ioexception.mcaddon.mixin.ScreenAccessor) screen).mcaddon$rebuildWidgets();
                }
            });
        }
    }


    /** What the pack reads of the options, and whether it hands its frame to the grade through `encodeFrame`. */
    static void writeState(FloatBuffer state, StateRows.Tick tick) {
        StateSlot.PARTS.put(state, Arrays.stream(VibrantVisuals.values()).filter(VibrantVisuals::on)
            .mapToInt(part -> 1 << part.ordinal()).reduce(0, (flags, bit) -> flags | bit));
        Reflections reflections = Reflections.OPTION.get();
        StateSlot.REFLECTIONS.put(state, reflections.mode.ordinal());
        ShadowQuality shadowQuality = ShadowQuality.OPTION.get();
        StateSlot.CASCADE_COUNT.put(state, shadowQuality.cascades.size());
        StateSlot.AIR_SLICES.put(state, VolumetricFogQuality.OPTION.get().slices);
        StateSlot.BLOCK_LIGHT_QUALITY.put(state, BlockLightQuality.OPTION.get().ordinal());
        StateSlot.NAMED_LIGHTS.put(state, VibrantPackFiles.namesLights() ? 1 : 0);
        StateSlot.MARCH_STEPS.put(state, reflections.marchSteps);
        StateSlot.MARCH_HALVINGS.put(state, reflections.marchHalvings);
        StateSlot.PROBE_SAMPLES.put(state, reflections.probeSamples);
        for (int index = 0; index < shadowQuality.cascades.size(); index++) {
            ShadowQuality.Cascade cascade = shadowQuality.cascades.get(index);
            float depth = cascade.depthBlocks();
            StateSlot.CASCADES.putAt(state, 4 * index, cascade.far(), cascade.bias() * depth,
                cascade.slope() * depth, cascade.taps());
            StateSlot.CASCADE_BOXES.putAt(state, 2 * index, cascade.middle(), cascade.halfWidth());
        }
        ShadowStyle shadows = VibrantSettings.active().shadows();
        StateSlot.SHADOW_TEXELS.put(state,
            shadows.texels(ShadowTexels.OPTION.get().texels, ShadowTexels.OVERRIDE.get()));
        StateSlot.BLOCKY_SHADOWS.put(state, shadows.blocky() ? 1 : 0);
        //? if >=26.2 {
        StateSlot.FRAME_ENCODED.put(state,
            VibrantVisuals.COLOUR_GRADING.on() || VibrantPack.drawsBedrockLight() ? 1 : 0);
        //?}
        StateSlot.DEBUG_TERM.put(state, VibrantDebug.drawn().ordinal());
    }
}
