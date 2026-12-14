package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

import java.util.Arrays;

/**
 * Bedrock's Preferences: Performance and Visuals set the shadow, volumetric fog and reflection quality,
 * and a quality set by hand to anything else makes it Custom. Bedrock picks a PC tier from the device,
 * which Java cannot rank. Performance is the third tier's Performance, which Bedrock 1.26.65.1 ran on
 * the owner's machine (FINDINGS-RE section 59.1), and Visuals is every quality at Ultra.
 */
public enum VibrantPreferences implements OptionChoice {
    PERFORMANCE("performance", ShadowQuality.ULTRA, VolumetricFogQuality.MEDIUM, Reflections.HIGH),
    VISUALS("visuals", ShadowQuality.ULTRA, VolumetricFogQuality.ULTRA, Reflections.ULTRA),
    CUSTOM("custom", null, null, null);

    public static final String KEY = "options.mcaddon.preferences";
    public static final OptionInstance<VibrantPreferences> OPTION = OptionChoice.option(KEY,
        PackNeed.VIBRANT_MODE.tooltip(KEY), values(), VISUALS, VibrantPreferences::apply);

    private final String name;
    private final ShadowQuality shadows;
    private final VolumetricFogQuality fog;
    private final Reflections reflections;

    VibrantPreferences(String name, ShadowQuality shadows, VolumetricFogQuality fog, Reflections reflections) {
        this.name = name;
        this.shadows = shadows;
        this.fog = fog;
        this.reflections = reflections;
    }

    /** Takes the preset whose qualities are the ones chosen now, or Custom where none is. */
    static void follow() {
        OPTION.set(Arrays.stream(values())
            .filter(preset -> preset.shadows == ShadowQuality.OPTION.get()
                && preset.fog == VolumetricFogQuality.OPTION.get()
                && preset.reflections == Reflections.OPTION.get())
            .findFirst()
            .orElse(CUSTOM));
        VibrantOptions.refreshScreen();
    }

    private void apply() {
        if (this == CUSTOM) return;
        ShadowQuality.OPTION.set(shadows);
        VolumetricFogQuality.OPTION.set(fog);
        Reflections.OPTION.set(reflections);
        VibrantOptions.refreshScreen();
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
