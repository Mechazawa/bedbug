package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

/**
 * Bedrock's Reflections, drawn by the Bedbug Vibrant shader pack, with the numbers of Bedrock's PC
 * presets: the samples its sky probe is blurred with, and the linear steps and halvings of its screen
 * space march. Low reflects the probe alone, as Bedrock's Low has screen space reflections off. Off
 * also leaves water reflecting Java's sky colour by Schlick's term. Ray Traced is the pack's own: Ultra
 * with a trace through the blocks around the camera in place of the march, as Bedrock's ray tracing
 * mode reflects what is off screen, fading into the march near the side of the traced blocks.
 * Bedrock's `ssr_scale` is left out, as the pack marches every pixel.
 */
public enum Reflections implements OptionChoice {
    OFF("off", Mode.OFF, 16, 0, 0),
    LOW("low", Mode.PROBE, 16, 0, 0),
    MEDIUM("medium", Mode.SCREEN_SPACE, 32, 300, 15),
    HIGH("high", Mode.SCREEN_SPACE, 64, 400, 20),
    ULTRA("ultra", Mode.SCREEN_SPACE, 64, 800, 40),
    RAY_TRACED("ray_traced", Mode.RAY_TRACED, 64, 800, 40);

    public static final String KEY = "options.mcaddon.reflections";
    public static final OptionInstance<Reflections> OPTION = OptionChoice.option(KEY,
        PackNeed.VIBRANT_PACK.tooltip(KEY), values(), ULTRA, value -> VibrantPreferences.follow());

    /** The way the pack reflects, by the number `state.glsl` reads it as. */
    public enum Mode { OFF, PROBE, SCREEN_SPACE, RAY_TRACED }

    public final Mode mode;
    public final int probeSamples;
    public final int marchSteps;
    public final int marchHalvings;
    private final String name;

    Reflections(String name, Mode mode, int probeSamples, int marchSteps, int marchHalvings) {
        this.name = name;
        this.mode = mode;
        this.probeSamples = probeSamples;
        this.marchSteps = marchSteps;
        this.marchHalvings = marchHalvings;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
