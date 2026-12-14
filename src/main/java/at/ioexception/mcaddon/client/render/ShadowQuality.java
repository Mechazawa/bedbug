package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

import java.util.List;

/**
 * Bedrock's Shadow Quality: the cascades of its PC presets (`shadow_configuration.pc.*.json`), each
 * with the slice of view depth it is built round, its depth bias and slope bias and its filter width,
 * and the filter width of the cloud shadow. Bedrock picks, for each point, the first cascade whose box
 * holds it (FINDINGS-RE section 51.2). The Bedbug Vibrant shader pack draws one map of 2048 texels over
 * 128 blocks and reads it, at each point, with the numbers of the cascade whose box holds the point.
 * Off draws no sun shadows, which Bedrock does not offer.
 */
public enum ShadowQuality implements OptionChoice {
    OFF("off", List.of(), 0),
    LOW("low", List.of(new Cascade(0, 1, 0.000275f, 0.00001f, 2)), 1),
    MEDIUM("medium", List.of(new Cascade(0, 0.25f, 0.000275f, 0.00003f, 8),
        new Cascade(0.25f, 0.5f, 0.0015f, 0.00004f, 4), new Cascade(0.5f, 1, 0.00275f, 0.00004f, 4)), 4),
    HIGH("high", List.of(new Cascade(0, 0.1666f, 0.000275f, 0.00001f, 8),
        new Cascade(0.1666f, 0.3333f, 0.0015f, 0.00004f, 8), new Cascade(0.3333f, 0.5f, 0.00275f, 0.00004f, 4),
        new Cascade(0.5f, 1, 0.003f, 0.00006f, 4)), 4),
    ULTRA("ultra", List.of(new Cascade(0, 0.1666f, 0.000275f, 0.00001f, 16),
        new Cascade(0.1666f, 0.3333f, 0.0015f, 0.00002f, 8), new Cascade(0.3333f, 0.5f, 0.00275f, 0.00004f, 4),
        new Cascade(0.5f, 1, 0.003f, 0.00006f, 4)), 16);

    public static final String KEY = "options.mcaddon.shadowQuality";
    public static final OptionInstance<ShadowQuality> OPTION = OptionChoice.option(KEY,
        PackNeed.VIBRANT_PACK.tooltip(KEY), values(), ULTRA, value -> VibrantPreferences.follow());
    /** Bedrock's `shadow_range.far`, which every preset states. */
    public static final float RANGE = 128;
    /** Bedrock's `shadow_range.near`, where the first cascade's slice starts. */
    public static final float NEAR = 0.025f;
    /** The most taps across Bedrock's shaders take, whatever a preset's width. */
    private static final int MOST_TAPS = 9;
    /**
     * The blocks across one texel of Bedrock's cloud layer, an orthographic box 300.26 blocks either
     * side of its centre over 2048 texels (FINDINGS-RE section 51.2).
     */
    private static final float CLOUD_TEXEL = 2 * 300.26f / 2048;

    public final List<Cascade> cascades;
    private final float cloudWidth;
    private final String name;

    ShadowQuality(String name, List<Cascade> cascades, float cloudWidth) {
        this.name = name;
        this.cascades = cascades;
        this.cloudWidth = cloudWidth;
    }

    /**
     * The blocks a cloud shadow's edge fades over on a surface and on the water's sun glint: its
     * filter's taps across, a texel each.
     */
    public float cloudEdge() {
        return taps(cloudWidth) * CLOUD_TEXEL;
    }

    /**
     * The same in the air, whose filter takes the width times the volumetric fog quality's shadow
     * filter scale (FINDINGS-RE section 59.7).
     */
    public float airCloudEdge(VolumetricFogQuality fog) {
        return taps(fog.shadowFilterScale * cloudWidth) * CLOUD_TEXEL;
    }

    private static int taps(float width) {
        return Math.clamp(Math.round(width), 1, MOST_TAPS);
    }

    @Override
    public String getSerializedName() {
        return name;
    }

    /**
     * One cascade: `from` and `range` are the shares of the view depth from {@link #NEAR} to
     * {@link #RANGE} its slice starts and ends at, `bias` and `slope` are in Bedrock's light space
     * depth of 0 to 1, `width` its filter's taps before Bedrock's cap.
     */
    public record Cascade(float from, float range, float bias, float slope, float width) {
        /**
         * The square of the tangent of half of the 70 degree vertical field of view times one plus the
         * square of the aspect 1060 by 690, which Bedrock 1.26.65.1 builds its cascade spheres with
         * (FINDINGS-RE section 79.1).
         */
        private static final double CORNER_SQUARED = 1.64738;

        public float near() {
            return NEAR + from * (RANGE - NEAR);
        }

        public float far() {
            return NEAR + range * (RANGE - NEAR);
        }

        /** The view depth along the camera's forward way its box is centred at: its slice's middle. */
        public float middle() {
            return 0.5f * (near() + far());
        }

        /** How far its box reaches either side of its centre across the light. */
        public float halfWidth() {
            double half = 0.5 * (far() - near());
            return (float) Math.sqrt(half * half + CORNER_SQUARED * far() * far());
        }

        public int taps() {
            return ShadowQuality.taps(width);
        }

        /**
         * The blocks of light space depth one unit of {@link #bias} and {@link #slope} spans: a box's
         * depth runs from 128 blocks toward the light from its centre to its half width beyond it.
         */
        public float depthBlocks() {
            return RANGE + halfWidth();
        }
    }
}
