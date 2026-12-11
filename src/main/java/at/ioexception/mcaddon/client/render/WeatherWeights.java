package at.ioexception.mcaddon.client.render;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

/**
 * The two weights by which Bedrock moves its Vibrant Visuals light into and out of weather, read from
 * the Bedrock client 1.26.65.1. The tint weight follows the weather, 1 while it rains and 0 in clear
 * weather, as a first-order filter of 49.8 seconds of real time; the sun's, the moon's and the
 * directional light's colours and the clouds' reach move by it. The fog weight follows the tint
 * weight the same way over 99 seconds, and moves the fog's distances. Here it rains while Java's rain
 * level at the camera's level is above nothing, and a new level starts both weights at its weather.
 */
public final class WeatherWeights {
    private static final double TINT_SECONDS = 49.8;
    private static final double FOG_SECONDS = 99;
    /** The longest gap counted between two ticks, so a paused game does not jump the weights. */
    private static final double LONGEST_STEP = 1;

    private static Level weighedIn;
    private static long lastNanos;
    private static float tint;
    private static float fog;

    private WeatherWeights() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(WeatherWeights::tick);
    }

    private static void tick(Minecraft client) {
        if (client.level == null) {
            weighedIn = null;
            return;
        }
        long now = System.nanoTime();
        float target = client.level.getRainLevel(1) > 0 ? 1 : 0;
        if (weighedIn != client.level) {
            tint = target;
            fog = target;
        } else {
            advance(target, Math.min((now - lastNanos) / 1e9, LONGEST_STEP));
        }
        weighedIn = client.level;
        lastNanos = now;
    }

    /** Puts both weights at the weather of the next tick, as a new level starts them. */
    public static void settle() {
        weighedIn = null;
    }

    /** Moves both weights `seconds` toward the weather `target`, 1 while it rains. */
    static void advance(float target, double seconds) {
        tint += (target - tint) * (float) -Math.expm1(-seconds / TINT_SECONDS);
        fog += (tint - fog) * (float) -Math.expm1(-seconds / FOG_SECONDS);
    }

    /** The weight the lights' colours and the clouds' reach take of the weather, from 0 to 1. */
    public static float tint() {
        return tint;
    }

    /** The weight the fog's distances take of the weather's, from 0 to 1. */
    public static float fog() {
        return fog;
    }
}
