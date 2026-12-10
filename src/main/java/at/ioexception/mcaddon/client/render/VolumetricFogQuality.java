package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

/**
 * Bedrock's Volumetric Fog Quality. Any level but Off draws the volumetric air. Under the Bedbug
 * Vibrant shader pack the level is the number of depth slices its march takes, Bedrock's PC
 * `depth_slices` (High has fewer than Medium there, over tiles a quarter the size). Without the pack
 * the air is one closed integral, which no level changes.
 */
public enum VolumetricFogQuality implements OptionChoice {
    OFF("off", 0),
    LOW("low", 32),
    MEDIUM("medium", 64),
    HIGH("high", 48),
    ULTRA("ultra", 96);

    public static final String KEY = "options.mcaddon.volumetricFogQuality";
    public static final OptionInstance<VolumetricFogQuality> OPTION = OptionChoice.option(KEY,
        PackNeed.NONE.tooltip(KEY), values(), ULTRA, value -> VibrantPreferences.follow());

    public final int slices;
    private final String name;

    VolumetricFogQuality(String name, int slices) {
        this.name = name;
        this.slices = slices;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
