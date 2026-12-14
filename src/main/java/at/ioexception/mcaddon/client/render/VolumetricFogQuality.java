package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

/**
 * Bedrock's Volumetric Fog Quality. Any level but Off draws the volumetric air, which only the Bedbug
 * Vibrant shader pack does. The level is the number of depth slices its march takes, Bedrock's PC
 * `depth_slices` (High has fewer than Medium there, over tiles a quarter the size), with the share of
 * a shadow filter's width the air takes, its `shadow_pcf_scale`: 0.25 at Medium, 0.5 at High and 1 at
 * Ultra (FINDINGS-RE section 59.7). Low takes Medium's share, which nothing read states.
 */
public enum VolumetricFogQuality implements OptionChoice {
    OFF("off", 0, 0),
    LOW("low", 32, 0.25f),
    MEDIUM("medium", 64, 0.25f),
    HIGH("high", 48, 0.5f),
    ULTRA("ultra", 96, 1);

    public static final String KEY = "options.mcaddon.volumetricFogQuality";
    public static final OptionInstance<VolumetricFogQuality> OPTION = OptionChoice.option(KEY,
        PackNeed.VIBRANT_PACK.tooltip(KEY), values(), ULTRA, value -> VibrantPreferences.follow());

    public final int slices;
    public final float shadowFilterScale;
    private final String name;

    VolumetricFogQuality(String name, int slices, float shadowFilterScale) {
        this.name = name;
        this.slices = slices;
        this.shadowFilterScale = shadowFilterScale;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
