package at.ioexception.mcaddon.bedrock.pbr;

import org.joml.Vector3f;

/**
 * Bedrock's `Sky.rgb` under water as it moves ({@link SurfaceLight.Ambient#underWater}), read from the
 * Bedrock client 1.26.65.1. The targets are taken one game tick at a time and every part but the push
 * eases by the time a tick spans; the push moves on once per drawn frame.
 *
 * The fog colour, the brightness `b` and the push `w` ease apart. The fog colour is the water fog's
 * own as Bedrock draws it: it takes its target at once on the first tick in water, moves `1 - 0.3^t`
 * of the way over `t` seconds while the eye stays in water and holds in the air. `w` follows its
 * target through two filters in series, each drawn frame while the eye is in water whatever the frame
 * rate: the first moves 0.1 of its gap, the second
 * 0.167446 of its gap to the first as the first stands after its move. It holds its last value in the
 * air. `b` follows its target through two first-order filters in series, the first at 2.1 and the
 * second at 1.21 a second, also in the air, where its target is the eye's light as it would be in
 * water. As the eye goes under, the eased colour is shown times
 * `min(1, 0.2 + 0.024 n)` at the `n`-th game tick since the first tick in water, so it is whole after
 * 34 ticks. Out of the water nothing is shown, and the air's colour stands at once.
 */
public final class UnderwaterAmbient {
    private static final float SECONDS_PER_TICK = 1 / 20f;
    private static final float RAMP_START = 0.2f;
    private static final float RAMP_PER_TICK = 0.024f;
    private static final float FOG_PER_TICK = perTick(Math.log(1 / 0.3));
    private static final float PUSH_FIRST_PER_FRAME = 0.1f;
    private static final float PUSH_PER_FRAME = 0.167446f;
    private static final double BRIGHTNESS_FIRST_RATE = 2.1;
    private static final double BRIGHTNESS_RATE = 1.21;
    private static final float BRIGHTNESS_FIRST_KEEPS = 1 - perTick(BRIGHTNESS_FIRST_RATE);
    private static final float BRIGHTNESS_KEEPS = 1 - perTick(BRIGHTNESS_RATE);
    /** The share of the first filter's gap a tick passes into the second's. */
    private static final float BRIGHTNESS_FROM_FIRST = (float) (BRIGHTNESS_FIRST_RATE
        / (BRIGHTNESS_FIRST_RATE - BRIGHTNESS_RATE)) * (BRIGHTNESS_KEEPS - BRIGHTNESS_FIRST_KEEPS);
    /** How near its target each eased part has to be for the colour to count as settled. */
    private static final float SETTLED_GAP = 1e-4f;

    private Vector3f fog;
    private Vector3f fogTarget;
    private float pushFirst;
    private float push;
    private float pushTarget;
    private float brightnessFirst;
    private float brightness;
    private float brightnessTarget;
    /** Game ticks since the first tick with the eye in water, or -1 while it is out. */
    private int ticksUnder = -1;

    /**
     * Moves the colour on one game tick toward the one the eye's light and the fog in force give.
     * The first tick puts every part at its target.
     */
    public void tick(Vector3f fogColour, int skyLevel, int blockLevel, int darkening, boolean underWater) {
        fogTarget = new Vector3f(fogColour);
        brightnessTarget = SurfaceLight.Ambient.underWaterBrightness(skyLevel, blockLevel, darkening);
        if (fog == null) {
            fog = new Vector3f(fogTarget);
            brightnessFirst = brightnessTarget;
            brightness = brightnessTarget;
            push = SurfaceLight.Ambient.underWaterPush(skyLevel, darkening);
            pushFirst = push;
        }
        if (underWater && ticksUnder < 0) {
            fog.set(fogTarget);
        } else if (underWater) {
            fog.lerp(fogTarget, FOG_PER_TICK);
        }
        // The two filters run without a break in Bedrock, every frame, so a tick moves both as the
        // continuous pair would over its twentieth of a second toward a target that holds still.
        float firstGap = brightnessFirst - brightnessTarget;
        brightness = brightnessTarget + (brightness - brightnessTarget) * BRIGHTNESS_KEEPS
            + firstGap * BRIGHTNESS_FROM_FIRST;
        brightnessFirst = brightnessTarget + firstGap * BRIGHTNESS_FIRST_KEEPS;
        if (!underWater) {
            ticksUnder = -1;
            pushTarget = push;
            return;
        }
        pushTarget = SurfaceLight.Ambient.underWaterPush(skyLevel, darkening);
        ticksUnder++;
    }

    /** Moves the push on one drawn frame toward the target the last tick took, while the eye is in water. */
    public void frame() {
        if (ticksUnder < 0) return;
        pushFirst += (pushTarget - pushFirst) * PUSH_FIRST_PER_FRAME;
        push += (pushFirst - push) * PUSH_PER_FRAME;
    }

    /** `Sky.rgb` as shown now, or null while the eye is out of the water. */
    public Vector3f shown() {
        if (ticksUnder < 0) return null;
        float ramp = Math.min(1, RAMP_START + RAMP_PER_TICK * ticksUnder);
        return SurfaceLight.Ambient.underWater(fog, brightness, push).mul(ramp);
    }

    /** Whether the colour stands where it will stay: out of the water, or done ramping and easing. */
    public boolean settled() {
        return ticksUnder < 0 || RAMP_START + RAMP_PER_TICK * ticksUnder >= 1
            && fog.distance(fogTarget) < SETTLED_GAP && Math.abs(push - pushTarget) < SETTLED_GAP
            && Math.abs(pushFirst - pushTarget) < SETTLED_GAP
            && Math.abs(brightnessFirst - brightnessTarget) < SETTLED_GAP
            && Math.abs(brightness - brightnessTarget) < SETTLED_GAP;
    }

    private static float perTick(double perSecond) {
        return 1 - (float) Math.exp(-perSecond * SECONDS_PER_TICK);
    }
}
