package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.platform.PlatformRender;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Bedrock's graphics mode, as far as Java draws it: Classic draws none of Vibrant Visuals, Vibrant
 * Visuals draws what its quality settings and its advanced parts turn on. Classic by default. Choosing
 * Vibrant Visuals has Iris draw with the Bedbug Vibrant shader pack where Iris is installed.
 */
public enum GraphicsMode implements OptionChoice {
    CLASSIC("classic"),
    VIBRANT_VISUALS("vibrant_visuals");

    public static final String KEY = "options.mcaddon.graphicsMode";
    public static final OptionInstance<GraphicsMode> OPTION = OptionChoice.option(KEY,
        value -> Tooltip.create(describe()), values(), CLASSIC, GraphicsMode::chosen);

    private final String name;

    GraphicsMode(String name) {
        this.name = name;
    }

    public static boolean vibrant() {
        return OPTION.get() == VIBRANT_VISUALS;
    }

    /**
     * The tooltip, which without Iris says what is drawn without it and what Iris adds, and while the game
     * draws with OpenGL where it offers Vulkan and the Iris installed runs there, that Vulkan draws
     * Vibrant Visuals faster.
     */
    public static Component describe() {
        MutableComponent tooltip = Component.translatable(VibrantPack.irisLoaded() ? KEY + ".tooltip"
            : KEY + ".tooltip.withoutIris");
        return PlatformRender.drawsWithOpenGlBesideVulkan() && VibrantPack.irisRunsOnVulkan()
            ? tooltip.append("\n\n").append(Component.translatable(KEY + ".tooltip.vulkan")) : tooltip;
    }

    private void chosen() {
        UnderwaterLight.relight();
        if (this == VIBRANT_VISUALS) {
            IrisPackSwitch.offer();
            at.ioexception.mcaddon.client.download.DownloadConsent.onVibrantChosen();
        } else {
            IrisPackSwitch.giveBack();
        }
        VibrantOptions.refreshScreen();
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
