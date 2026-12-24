package at.ioexception.mcaddon.client.render;

import net.fabricmc.loader.api.FabricLoader;
import java.util.Locale;

/**
 * One term of the Bedbug Vibrant pack's lighting drawn in place of every lit pixel, for comparing the
 * terms with a frame capture of Bedrock's. The pack hands the term on as the scene light the colour
 * grade reads, so `UngradedFrame` and `capture.py --ungraded` read it in lux, or as a plain number
 * where the term is one. Pixels the deferred pass does not light read nothing. A development run
 * starts with the term `-Dmcaddon.debugTerm=<name>` names; any other run draws none.
 */
public enum VibrantDebug {
    OFF,
    /**
     * The sky light from 0 to 1, the sky reflection's weight, and on a texel with a subsurface share the
     * way its face looks: 1 down, 2 up, 3 west, 4 east, 5 north, 6 south.
     */
    SKY,
    /** The diffuse ambient light, in lux. */
    AMBIENT,
    /** The sun's or the moon's light on a white texel, the subsurface light included, in lux. */
    DIRECT,
    /** The indirect specular, in lux. */
    SPECULAR,
    /** The albedo, decoded. */
    ALBEDO,
    /** How much of the sun the shadows let through, how much comes through from behind, the subsurface share. */
    SUBSURFACE,
    /** The sky probe the indirect specular reads, before its weight, in lux. */
    PROBE,
    /** The split sum `F0 A + B`, then `A` and `B`. */
    SPLIT;

    private static VibrantDebug drawn = FabricLoader.getInstance().isDevelopmentEnvironment()
        ? valueOf(System.getProperty("mcaddon.debugTerm", "off").toUpperCase(Locale.ROOT)) : OFF;

    public static VibrantDebug drawn() {
        return drawn;
    }

    public static void draw(VibrantDebug term) {
        drawn = term;
    }
}
