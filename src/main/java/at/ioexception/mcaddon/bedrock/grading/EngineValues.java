package at.ioexception.mcaddon.bedrock.grading;

/**
 * The numbers Bedrock's post chain reads that its engine sets rather than a pack, in one place.
 *
 * The renderer files are Bedrock's `average_luminance.json` and `tone_mapping.json` (game 1.26.23).
 * The `generic` curve's five numbers are in no file Mojang ships; these are the only public ones,
 * from the Escheridia shader pack's `TonemapGeneric` (MIT), which names no source. They map the
 * brightest fifth of an auto exposed frame to 0.139 on screen, which is where Bedrock's own
 * screenshots of dim places put it (0.13 under water, 0.15 in a cave lit through a shaft).
 */
public final class EngineValues {
    /** Lottes's contrast, the `a` of `x^a / (b x^a + c)`. */
    public static final float GENERIC_CONTRAST = 1f;
    public static final float GENERIC_SCALE = 0.997265f;
    public static final float GENERIC_OFFSET = 1.1152f;
    /** The power of the curve's output at which a colour runs to white. */
    public static final float GENERIC_CROSSTALK = 25f;
    /** The exponent a colour's ratio to its brightest channel is mixed toward white in. */
    public static final float GENERIC_CROSS_SATURATION = 1f;

    /** The histogram's 256 bins span log2 luminance from this across {@link #HISTOGRAM_RANGE}. */
    public static final float HISTOGRAM_MIN_LOG = -3f;
    public static final float HISTOGRAM_RANGE = 20f;
    /** The share of the histogram's weight below the part averaged, and below its top. */
    public static final float QUANTILE_LOW = 0.8f;
    public static final float QUANTILE_HIGH = 1f;

    /** `min_luminance` and `max_luminance`, read as log2 bounds on the adapted average. */
    public static final float MIN_LOG_LUMINANCE = -3f;
    public static final float MAX_LOG_LUMINANCE = 4f;

    /** `exposure_compensation` 0 of the constant mode, read in stops. */
    public static final float COMPENSATION_STOPS = 0f;

    /** `adaptive_time_coefficient`, `light_adaptation` and `dark_adaptation`, per second. */
    public static final float ADAPTIVE_TIME = 1f;
    public static final float LIGHT_ADAPTATION = 1f;
    public static final float DARK_ADAPTATION = 1f;

    /** `min_white_point`: the least white point the tone mappers but `generic` are given. */
    public static final float MIN_WHITE_POINT = 1f;

    /** The scene luminance auto exposure brings a frame's average to. */
    public static final float MIDDLE_GREY = 0.18f;

    /**
     * The contrast pivot as a factor of the average luminance, `ColorGrading_Misc.x`. No file states
     * it; contrast about the average itself is what leaves the average grey.
     */
    public static final float CONTRAST_PIVOT = 1f;

    /**
     * Where the shadows end and the highlights begin, as factors of the average, when a file switches
     * a band on and leaves its edge out. No default is published; at the average each band covers its
     * whole side of it.
     */
    public static final float DEFAULT_EDGE = 1f;

    private EngineValues() {
    }
}
