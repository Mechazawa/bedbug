package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

/**
 * Bedrock's Volumetric Fog Quality. Any level but Off draws the volumetric air, which only the Bedbug
 * Vibrant shader pack does. The level is the number of depth slices its march takes, Bedrock's PC
 * `depth_slices` (High has fewer than Medium there, over tiles a quarter the size).
 */
public enum VolumetricFogQuality implements OptionChoice {
    OFF("off", 0),
    LOW("low", 32),
    MEDIUM("medium", 64),
    HIGH("high", 48),
    ULTRA("ultra", 96);

    public static final String KEY = "options.mcaddon.volumetricFogQuality";
    public static final OptionInstance<VolumetricFogQuality> OPTION = OptionChoice.option(KEY,
        PackNeed.VIBRANT_PACK.tooltip(KEY), values(), ULTRA, value -> VibrantPreferences.follow());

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
