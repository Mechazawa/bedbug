package at.ioexception.mcaddon.bedrock.grading;

/**
 * Bedrock's auto exposure, over the scene light Java's frame stands for.
 *
 * Bedrock builds a histogram of the frame's log2 luminance (`BuildHistogram`), averages the bins
 * between two quantiles of its weight (`CalculateAverage`), moves the last frame's average toward
 * that in log2 at a rate per second, and exposes the frame by the middle grey over the average,
 * clamped, times the compensation (`ColorPostProcess`), before it tone maps. A pixel counts in the
 * histogram less the further it lies from the middle of the frame. `exposure.glsl` and
 * `colour_grade.glsl` are the same arithmetic on the frame.
 *
 * Java's frame is light already in range. It is taken as what `generic` shows of a scene exposed at
 * {@link #REFERENCE}, the exposure of an average at the top clamp, so a frame whose brightest fifth
 * stands at or over the 0.117 `generic` makes of the middle grey keeps Java's brightness, as
 * Bedrock's daylight frames stand over the auto exposed ones in its screenshots, and a darker frame
 * is brought up toward it by up to the seven stops the clamps span.
 */
public final class AutoExposure {
    public static final float MIN_AVERAGE = EngineValues.EV_ZERO
        * (float) Math.pow(2, EngineValues.MIN_LUMINANCE_EV);
    public static final float MAX_AVERAGE = EngineValues.EV_ZERO
        * (float) Math.pow(2, EngineValues.MAX_LUMINANCE_EV);
    /** The white point the tone mappers but `generic` are given, before the exposure. */
    public static final float WHITE_POINT = Math.max(EngineValues.MIDDLE_GREY
        * (float) Math.pow(2, EngineValues.F_STOP), EngineValues.MIN_WHITE_POINT);
    public static final float COMPENSATION = (float) Math.pow(2, EngineValues.COMPENSATION_STOPS);

    /** The exposure Java's frame is taken to be shown at. */
    public static final float REFERENCE = EngineValues.MIDDLE_GREY / MAX_AVERAGE * COMPENSATION;

    /** The histogram's bins; the first holds what is too dark to place in the others. */
    static final int BINS = 256;
    static final float DARKEST = 0.00095f;

    private static final float[] LUMA = {0.2126f, 0.7152f, 0.0722f};

    private AutoExposure() {
    }

    /** The scene light a pixel of Java's frame stands for, from its linear light. */
    public static float[] scene(float[] shown) {
        float[] exposed = ToneMapper.unmapGeneric(shown);
        return new float[] {exposed[0] / REFERENCE, exposed[1] / REFERENCE, exposed[2] / REFERENCE};
    }

    public static float luminance(float[] colour) {
        return colour[0] * LUMA[0] + colour[1] * LUMA[1] + colour[2] * LUMA[2];
    }

    /**
     * The average of a frame of these scene luminances, `across` of them a row, each weighing what
     * {@link EngineValues#HISTOGRAM_CENTRE_WEIGHT} gives the middle of its cell.
     */
    public static float average(float[] luminances, int across) {
        int down = luminances.length / across;
        float[] counts = new float[BINS];
        for (int index = 0; index < luminances.length; index++) {
            float x = (index % across + 0.5f) / across - 0.5f;
            float y = (index / across + 0.5f) / down - 0.5f;
            counts[bin(luminances[index])] += (float) Math.floor(256
                * Math.exp(-EngineValues.HISTOGRAM_CENTRE_WEIGHT * (x * x + y * y))) / 256;
        }
        float total = 0;
        for (int bin = 1; bin < BINS; bin++) {
            total += counts[bin];
        }
        float low = total * EngineValues.QUANTILE_LOW;
        float high = total * EngineValues.QUANTILE_HIGH;
        float below = 0;
        float weighted = 0;
        float taken = 0;
        for (int bin = 1; bin < BINS; bin++) {
            float from = Math.max(below, low);
            float share = Math.max(Math.min(below + counts[bin], high), from) - from;
            weighted += share * bin;
            taken += share;
            below += counts[bin];
        }
        float log = (weighted / Math.max(taken, 1) - 1) * EngineValues.HISTOGRAM_RANGE / (BINS - 2)
            + EngineValues.HISTOGRAM_MIN_LOG;
        return (float) Math.pow(2, log);
    }

    static int bin(float luminance) {
        if (luminance < DARKEST) return 0;
        double place = (Math.log(luminance) / Math.log(2) - EngineValues.HISTOGRAM_MIN_LOG)
            / EngineValues.HISTOGRAM_RANGE;
        return (int) (Math.clamp(place, 0, 1) * (BINS - 2) + 1);
    }

    /** The average after `seconds` of moving from the last one toward this frame's, in log2. */
    public static float adapt(float last, float current, float seconds) {
        double from = Math.clamp(Math.log(Math.max(last, DARKEST)) / Math.log(2), EngineValues.HISTOGRAM_MIN_LOG,
            EngineValues.HISTOGRAM_MIN_LOG + EngineValues.HISTOGRAM_RANGE);
        double to = Math.log(current) / Math.log(2);
        double rate = to > from ? EngineValues.LIGHT_ADAPTATION : EngineValues.DARK_ADAPTATION;
        return (float) Math.pow(2, from + (to - from) * (1 - Math.exp(-seconds * EngineValues.ADAPTIVE_TIME * rate)));
    }

    public static float clamped(float average) {
        return Math.clamp(average, MIN_AVERAGE, MAX_AVERAGE);
    }

    /** What the frame is multiplied by before it is tone mapped, at this adapted average. */
    public static float exposure(float average) {
        return EngineValues.MIDDLE_GREY / clamped(average) * COMPENSATION;
    }
}
