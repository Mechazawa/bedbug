package at.ioexception.mcaddon.client.render;

import java.util.function.BooleanSupplier;

/**
 * What of Vibrant Visuals is drawn now: nothing while the graphics mode is Classic, and otherwise what
 * the quality settings and the advanced parts turn on. The constants are the bits of slot 0 of
 * {@link VibrantPack#STATE}, in the order `state.glsl` names them.
 */
public enum VibrantVisuals {
    COLOUR_GRADING(VibrantPart.COLOUR_GRADING.option::get),
    SKY_SCATTERING(VibrantPart.SKY_SCATTERING.option::get),
    /** Drawn only by the Bedbug Vibrant shader pack. */
    VOLUMETRIC_FOG(() -> VolumetricFogQuality.OPTION.get() != VolumetricFogQuality.OFF && VibrantPack.drawing()),
    /** Drawn only by the Bedbug Vibrant shader pack. */
    WATER(() -> VibrantPart.WATER.option.get() && VibrantPack.drawing()),
    /** Drawn only by the Bedbug Vibrant shader pack. */
    PBR(() -> VibrantPart.PBR.option.get() && VibrantPack.drawing()),
    /** Drawn only by the Bedbug Vibrant shader pack, as Java's renderer has no shadow map. */
    SUN_SHADOWS(() -> ShadowQuality.OPTION.get() != ShadowQuality.OFF),
    /** Drawn only by the Bedbug Vibrant shader pack, which finds the blocks shedding light in its shadow pass. */
    POINT_LIGHTS(() -> BlockLightQuality.OPTION.get() != BlockLightQuality.STANDARD);

    private final BooleanSupplier chosen;

    VibrantVisuals(BooleanSupplier chosen) {
        this.chosen = chosen;
    }

    public boolean on() {
        return GraphicsMode.vibrant() && chosen.getAsBoolean();
    }
}
