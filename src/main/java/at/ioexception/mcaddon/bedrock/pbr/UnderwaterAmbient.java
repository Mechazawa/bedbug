package at.ioexception.mcaddon.bedrock.pbr;

import org.joml.Vector3f;

/**
 * Bedrock's `Sky.rgb` under water as it moves ({@link SurfaceLight.Ambient#underWater}), read from the
 * Bedrock client 1.26.65.1. The targets and the brightness move one game tick at a time; the fog
 * colour and the push `w` move once per drawn frame.
 *
 * The brightness `b` moves a tenth of the way to its target each tick, from nothing: with the eye in
 * water, lava or powder snow the target is the eye's light ({@link SurfaceLight.Ambient#underWaterBrightness}),
 * in the air it is 1, and in the End `b` is 1 at once. The fog colour takes its target, the water fog's
 * own colour times `b`, at once on the first tick in water, moves `1 - 0.3^t` of the way over `t`
 * seconds of drawn frames while the eye stays in water, and holds in the air. `w` follows its target
 * through two filters in series, each drawn frame while the eye is in water whatever the frame rate:
 * the first moves 0.1 of its gap, the second 0.167446 of its gap to the first as the first stands after
 * its move. It holds its last value in the air.
 *
 * The colour is shown times `min(1, 0.2 + 0.48 x)`, `x` being the water vision timer: it gains 0.05 a
 * tick in water up to 10 and loses 0.5 a tick out of it, so from a dry start the colour is whole after
 * 34 ticks, and a short time out of the water leaves part of it. Out of the water nothing is shown, and
 * the air's colour stands at once.
 */
public final class UnderwaterAmbient {
    /**
     * What the camera's block holds on one game tick. `underWater` is a water whose colour is drawn,
     * `inFluid` any water, lava or powder snow.
     */
    public record Eye(int skyLevel, int blockLevel, int darkening, boolean underWater, boolean inFluid,
        boolean end) {
    }

    private static final float BRIGHTNESS_PER_TICK = 0.1f;
    private static final double FOG_KEEPS_PER_SECOND = 0.3;
    private static final float PUSH_FIRST_PER_FRAME = 0.1f;
    private static final float PUSH_PER_FRAME = 0.167446f;
    private static final float RAMP_START = 0.2f;
    private static final float RAMP_PER_VISION = 0.48f;
    private static final float VISION_GAINED_PER_TICK = 0.05f;
    private static final float VISION_LOST_PER_TICK = 0.5f;
    private static final float MOST_VISION = 10;
    /** How near its target each eased part has to be for the colour to count as settled. */
    private static final float SETTLED_GAP = 1e-4f;

    private Vector3f fog;
    private Vector3f fogColour;
    private float pushFirst;
    private float push;
    private float pushTarget;
    private float brightness;
    private float brightnessTarget;
    private float vision;
    /** The timer as this tick's colour is shown with it, which is before the tick moves it. */
    private float shownVision;
    private boolean under;

    /** Moves on one game tick. The first tick puts the push at its target. */
    public void tick(Vector3f waterColour, Eye eye) {
        fogColour = new Vector3f(waterColour);
        brightnessTarget = eye.inFluid() && !eye.end()
            ? SurfaceLight.Ambient.underWaterBrightness(eye.skyLevel(), eye.blockLevel(), eye.darkening()) : 1;
        brightness = eye.end() ? 1 : brightness + (brightnessTarget - brightness) * BRIGHTNESS_PER_TICK;
        shownVision = vision;
        vision = eye.underWater() ? Math.min(MOST_VISION, vision + VISION_GAINED_PER_TICK)
            : Math.max(0, vision - VISION_LOST_PER_TICK);
        if (fog == null) {
            fog = target();
            push = SurfaceLight.Ambient.underWaterPush(eye.skyLevel(), eye.darkening());
            pushFirst = push;
            pushTarget = push;
        }
        if (eye.underWater()) {
            if (!under) fog.set(target());
            pushTarget = SurfaceLight.Ambient.underWaterPush(eye.skyLevel(), eye.darkening());
        }
        under = eye.underWater();
    }

    /**
     * Moves the fog colour and the push on one drawn frame of `seconds` of real time toward what the
     * last tick took, while the eye is in water.
     */
    public void frame(float seconds) {
        if (!under) return;
        fog.lerp(target(), 1 - (float) Math.pow(FOG_KEEPS_PER_SECOND, seconds));
        pushFirst += (pushTarget - pushFirst) * PUSH_FIRST_PER_FRAME;
        push += (pushFirst - push) * PUSH_PER_FRAME;
    }

    /** `Sky.rgb` as shown now, or null while the eye is out of the water. */
    public Vector3f shown() {
        if (!under) return null;
        return SurfaceLight.Ambient.underWater(fog, 1, push).mul(ramp());
    }

    /** Whether the colour stands where it will stay: out of the water, or done ramping and easing. */
    public boolean settled() {
        return !under || ramp() >= 1 && fog.distance(target()) < SETTLED_GAP
            && Math.abs(push - pushTarget) < SETTLED_GAP && Math.abs(pushFirst - pushTarget) < SETTLED_GAP
            && Math.abs(brightness - brightnessTarget) < SETTLED_GAP;
    }

    private Vector3f target() {
        return new Vector3f(fogColour).mul(brightness);
    }

    private float ramp() {
        return Math.min(1, RAMP_START + RAMP_PER_VISION * shownVision);
    }
}
