package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

/**
 * Bedrock's Block Light Quality, drawn by the Bedbug Vibrant shader pack. Standard lights the world
 * with Java's block light alone. Volumetric Lights scatters every block's light in the volumetric air
 * and leaves surfaces to Java's block light. Point Lights also lights surfaces from every block that
 * sheds light. Point Lights+ also lets a block Java draws opaque stand between a point light and a
 * surface and shade it, which Bedrock's Point Lights+ and ++ do with a shadow map per light.
 */
public enum BlockLightQuality implements OptionChoice {
    STANDARD("standard"),
    VOLUMETRIC_LIGHTS("volumetric_lights"),
    POINT_LIGHTS("point_lights"),
    POINT_SHADOWS("point_shadows");

    public static final String KEY = "options.mcaddon.blockLightQuality";
    public static final OptionInstance<BlockLightQuality> OPTION = OptionChoice.option(KEY,
        PackNeed.VIBRANT_PACK.tooltip(KEY), values(), STANDARD, value -> { });

    private final String name;

    BlockLightQuality(String name) {
        this.name = name;
    }

    /** Whether point lights reach surfaces, which the pack then relights with Bedrock's light. */
    public boolean lightsSurfaces() {
        return compareTo(POINT_LIGHTS) >= 0;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
