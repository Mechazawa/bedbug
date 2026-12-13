package at.ioexception.mcaddon.bedrock.grading;

/**
 * The numbers Bedrock's post chain reads that its engine sets rather than a pack, in one place.
 *
 * The renderer files are Bedrock's `average_luminance.json` and `tone_mapping.json` (game 1.26.23).
 * The engine's own defaults and the way it turns the files' fields into the shader's uniforms were
 * read off the 1.26.65.1 client by static analysis (`scratchpad/bedrock-re/FINDINGS-RE.md` of the main
 * checkout): its render settings constructor and the functions filling `ColorPostProcessing`'s and
 * `LuminanceHistogram`'s uniforms.
 */
public final class EngineValues {
    /** `generic` is Lottes's 2016 curve with a shoulder of one, set from these four by the engine. */
    public static final float GENERIC_CONTRAST = 1f;
    public static final float GENERIC_MID_IN = 0.3f;
    public static final float GENERIC_MID_OUT = 0.18f;
    public static final float GENERIC_HDR_MAX = 500f;
    /** The power of the curve's output at which a colour runs to white. */
    public static final float GENERIC_CROSSTALK = 25f;
    /** The exponent a colour's ratio to its brightest channel is mixed toward white in. */
    public static final float GENERIC_CROSS_SATURATION = 8f;

    private static final float CURVED_MID_IN = (float) Math.pow(GENERIC_MID_IN, GENERIC_CONTRAST);
    private static final float CURVED_HDR_MAX = (float) Math.pow(GENERIC_HDR_MAX, GENERIC_CONTRAST);
    /**
     * The curve's `b` and `c`, worked out from the four as the engine works them out, in single
     * precision: `c` comes out 1.3675232 where double precision gives 1.3674872.
     */
    public static final float GENERIC_SCALE = (CURVED_MID_IN - CURVED_HDR_MAX * GENERIC_MID_OUT)
        / (CURVED_MID_IN * GENERIC_MID_OUT - CURVED_HDR_MAX * GENERIC_MID_OUT);
    public static final float GENERIC_OFFSET = CURVED_HDR_MAX - CURVED_HDR_MAX * GENERIC_SCALE;

    /** The histogram's 256 bins span log2 luminance from this across {@link #HISTOGRAM_RANGE}. */
    public static final float HISTOGRAM_MIN_LOG = -3f;
    public static final float HISTOGRAM_RANGE = 20f;
    /**
     * How fast a pixel's weight in the histogram falls away from the middle of the frame: it counts
     * `floor(256 exp(-25 d^2)) / 256`, `d` its distance from the middle with each axis running 0 to 1,
     * so a pixel over 0.471 from the middle counts nothing (`CenterWeight`, read from the Bedrock
     * client 1.26.65.1).
     */
    public static final float HISTOGRAM_CENTRE_WEIGHT = 25f;
    /** The share of the histogram's weight below the part averaged, and below its top. */
    public static final float QUANTILE_LOW = 0.8f;
    public static final float QUANTILE_HIGH = 1f;

    /**
     * `min_luminance` and `max_luminance`, in stops over the luminance {@link #EV_ZERO}: the engine
     * clamps the adapted average to `0.125 * 2^ev` of each.
     */
    public static final float MIN_LUMINANCE_EV = -3f;
    public static final float MAX_LUMINANCE_EV = 4f;
    public static final float EV_ZERO = 0.125f;

    /** `exposure_compensation` 0 of the constant mode, in stops. */
    public static final float COMPENSATION_STOPS = 0f;

    /** `f_stop`: the white point the tone mappers but `generic` read is the middle grey times `2^f_stop`. */
    public static final float F_STOP = 19f;

    /**
     * `adaptive_time_coefficient`, `light_adaptation` and `dark_adaptation`, per second, the light
     * rate taken while the average rises and the dark one while it falls.
     */
    public static final float ADAPTIVE_TIME = 1f;
    public static final float LIGHT_ADAPTATION = 1f;
    public static final float DARK_ADAPTATION = 1f;

    /** `min_white_point`: the least white point the tone mappers but `generic` are given. */
    public static final float MIN_WHITE_POINT = 1f;

    /** The scene luminance auto exposure brings a frame's average to. */
    public static final float MIDDLE_GREY = 0.18f;

    /** The contrast pivot as a factor of the average luminance, `ColorGrading_Misc.x`. */
    public static final float CONTRAST_PIVOT = 1f;

    /**
     * Where the shadows end and the highlights begin, as factors of the average, when a file switches
     * a band on and leaves its edge out: the engine's `ColorGrading_Misc.z` and `.y` defaults.
     */
    public static final float DEFAULT_EDGE = 1f;

    /**
     * Bedrock's local exposure (`LocalExposureParams`): how much of the distance between a pixel's
     * surroundings and the frame's average is kept, how much of the pixel's own detail over its
     * surroundings, and the share of the blurred log luminance in the surroundings, the rest being the
     * bilateral grid's. No pack sets them. `local_exposure.glsl` holds the same numbers.
     */
    public static final float LOCAL_BASE_CONTRAST = 0.75f;
    public static final float LOCAL_DETAIL = 1f;
    public static final float LOCAL_GAUSSIAN_SHARE = 0.4f;
    /** The log2 luminance the local exposure reads, `LuminanceRangeParams`. */
    public static final float LOCAL_LOG_LOW = -10f;
    public static final float LOCAL_LOG_HIGH = 20f;

    /**
     * The frame's pixels across a cell of the local exposure's bilateral grid. Bedrock builds the grid
     * from its bloom pyramid's second level and cuts that level into 8 cells across, about 32 of its
     * texels, at 1060 pixels: so a cell is 128 pixels here, and every texel of the level lies in the
     * cell `int(cells (x + 0.5) / width)`. The grid's 32 slices and its filter are in the passes beside
     * `local_exposure.glsl`.
     */
    public static final int LOCAL_EXPOSURE_CELL = 4 * 32;
    /** The bloom pyramid's level the bilateral grid is built from, counted from one at half the frame. */
    public static final int LOCAL_GRID_LEVEL = 2;
    /** The bloom pyramid's level the local exposure's Gaussian blurs, before the way up adds into it. */
    public static final int LOCAL_BLUR_LEVEL = 4;
    /**
     * Bedrock's bloom on PC (FINDINGS-RE section 48.4, from a RenderDoc capture of 1.26.65.1): the share
     * of the pyramid added to the locally exposed scene light (`BloomParams.x`), with a threshold of
     * nothing, and how many levels the pyramid has, the first at half the frame. `bloom.glsl` holds the
     * same share.
     */
    public static final float BLOOM_INTENSITY = 0.02f;
    public static final int BLOOM_LEVELS = 6;

    private EngineValues() {
    }
}
