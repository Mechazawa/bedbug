package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

/**
 * Bedrock's Block Light Quality, drawn by the Bedbug Vibrant shader pack. Standard lights the world
 * with Java's block light alone. Volumetric Lights scatters every block's light in the volumetric air
 * and leaves surfaces to Java's block light. Point Lights also lights surfaces from every block that
 * sheds light. Bedrock's Point Lights+ and ++ add only point light shadows, which the pack does not draw.
 */
public enum BlockLightQuality implements OptionChoice {
    STANDARD("standard"),
    VOLUMETRIC_LIGHTS("volumetric_lights"),
    POINT_LIGHTS("point_lights");

    public static final String KEY = "options.mcaddon.blockLightQuality";
    public static final OptionInstance<BlockLightQuality> OPTION = OptionChoice.option(KEY,
        PackNeed.VIBRANT_PACK.tooltip(KEY), values(), STANDARD, value -> { });

    private final String name;

    BlockLightQuality(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
