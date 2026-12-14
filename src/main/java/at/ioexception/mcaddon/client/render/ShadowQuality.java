package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

import java.util.List;

/**
 * Bedrock's Shadow Quality: the cascades of its PC presets (`shadow_configuration.pc.*.json`), each
 * with the view depth it reaches, its depth bias and slope bias and its filter width, and the filter
 * width of the cloud shadow. The Bedbug Vibrant shader pack draws one map of 2048 texels over 128
 * blocks and reads it, at each point, with the numbers of the first cascade whose view depth holds the
 * point. Off draws no sun shadows, which Bedrock does not offer.
 */
public enum ShadowQuality implements OptionChoice {
    OFF("off", List.of(), 0),
    LOW("low", List.of(new Cascade(1, 0.000275f, 0.00001f, 2)), 1),
    MEDIUM("medium", List.of(new Cascade(0.25f, 0.000275f, 0.00003f, 8), new Cascade(0.5f, 0.0015f, 0.00004f, 4),
        new Cascade(1, 0.00275f, 0.00004f, 4)), 4),
    HIGH("high", List.of(new Cascade(0.1666f, 0.000275f, 0.00001f, 8), new Cascade(0.3333f, 0.0015f, 0.00004f, 8),
        new Cascade(0.5f, 0.00275f, 0.00004f, 4), new Cascade(1, 0.003f, 0.00006f, 4)), 4),
    ULTRA("ultra", List.of(new Cascade(0.1666f, 0.000275f, 0.00001f, 16), new Cascade(0.3333f, 0.0015f, 0.00002f, 8),
        new Cascade(0.5f, 0.00275f, 0.00004f, 4), new Cascade(1, 0.003f, 0.00006f, 4)), 16);

    public static final String KEY = "options.mcaddon.shadowQuality";
    public static final OptionInstance<ShadowQuality> OPTION = OptionChoice.option(KEY,
        PackNeed.VIBRANT_PACK.tooltip(KEY), values(), ULTRA, value -> VibrantPreferences.follow());
    /** Bedrock's `max_shadow_distance`, which every preset states. */
    public static final float RANGE = 128;
    /** The most taps across Bedrock's shaders take, whatever a preset's width. */
    private static final int MOST_TAPS = 9;
    /**
     * The blocks across one texel of the cloud shadow. Bedrock's cloud layer is a layer of its cascade
     * array, whose extent no file states, so it is taken as wide as the shadow's whole range,
     * 256 blocks over 2048 texels.
     */
    private static final float CLOUD_TEXEL = 2 * RANGE / 2048;

    public final List<Cascade> cascades;
    private final float cloudWidth;
    private final String name;

    ShadowQuality(String name, List<Cascade> cascades, float cloudWidth) {
        this.name = name;
        this.cascades = cascades;
        this.cloudWidth = cloudWidth;
    }

    /** The blocks a cloud shadow's edge fades over: its filter's taps across, a texel each. */
    public float cloudEdge() {
        return taps(cloudWidth) * CLOUD_TEXEL;
    }

    private static int taps(float width) {
        return Math.clamp(Math.round(width), 1, MOST_TAPS);
    }

    @Override
    public String getSerializedName() {
        return name;
    }

    /**
     * One cascade: `range` is the share of {@link #RANGE} its view depth reaches, `bias` and `slope`
     * are in Bedrock's light space depth of 0 to 1, `width` its filter's taps before Bedrock's cap.
     */
    public record Cascade(float range, float bias, float slope, float width) {
        /**
         * The half widths of the four cascade boxes Bedrock 1.26.65.1 draws at Ultra, against the view
         * depth each reaches. A box's depth runs 128 blocks past its half width, so a light space depth
         * of one is that many blocks. The other presets' boxes are read off the same line by the view
         * depth their cascades reach.
         */
        private static final float[][] ULTRA_BOXES = {{21.33f, 29.4f}, {42.67f, 55.8f}, {64, 82.8f}, {128, 167.4f}};

        public float far() {
            return range * RANGE;
        }

        public int taps() {
            return ShadowQuality.taps(width);
        }

        /** The blocks of light space depth one unit of {@link #bias} and {@link #slope} spans. */
        public float depthBlocks() {
            float far = far();
            int above = 1;
            while (above < ULTRA_BOXES.length - 1 && ULTRA_BOXES[above][0] < far) above++;
            float[] low = ULTRA_BOXES[above - 1];
            float[] high = ULTRA_BOXES[above];
            float halfWidth = low[1] + (far - low[0]) / (high[0] - low[0]) * (high[1] - low[1]);
            return RANGE + halfWidth;
        }
    }
}
