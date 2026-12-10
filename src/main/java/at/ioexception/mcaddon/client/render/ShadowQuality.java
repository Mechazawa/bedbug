package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

/**
 * Bedrock's Shadow Quality, which the Bedbug Vibrant shader pack draws as the width of the filter it
 * reads the sun's shadow map with: the first cascade's `cascade_pcf_width` of Bedrock's PC presets, 2,
 * 8, 8 and 16 taps across, the last held to the 9 Bedrock's shader allows. Bedrock's cascades and
 * resolutions are left out: the pack draws one map of 2048 texels over 128 blocks, which is Bedrock's
 * Low. Off draws no sun shadows, which Bedrock does not offer.
 */
public enum ShadowQuality implements OptionChoice {
    OFF("off", 0),
    LOW("low", 2),
    MEDIUM("medium", 8),
    HIGH("high", 8),
    ULTRA("ultra", 9);

    public static final String KEY = "options.mcaddon.shadowQuality";
    public static final OptionInstance<ShadowQuality> OPTION = OptionChoice.option(KEY,
        PackNeed.VIBRANT_PACK.tooltip(KEY), values(), ULTRA, value -> VibrantPreferences.follow());

    public final int taps;
    private final String name;

    ShadowQuality(String name, int taps) {
        this.name = name;
        this.taps = taps;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
