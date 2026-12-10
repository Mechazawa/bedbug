package at.ioexception.mcaddon.client.render;

import net.minecraft.nbt.CompoundTag;

import java.util.List;

/**
 * Reads the Vibrant Visuals options as `options.txt` held them before the graphics mode and Bedrock's
 * quality settings, one switch per part, into today's. Sun Shadows, Volumetric Fog and Screen space
 * reflections were what Ultra draws now. A file that turned on no part never used Vibrant Visuals, so
 * its four advanced parts take today's default of on.
 */
public final class LegacyVibrantOptions {
    private static final List<String> PARTS = List.of("colourGrading", "skyScattering", "water", "pbr");
    private static final List<String> RETIRED = List.of("sunShadows", "volumetricFog", "pointLights");

    private LegacyVibrantOptions() {
    }

    public static CompoundTag migrate(CompoundTag options) {
        if (options.contains("mcaddon.graphicsMode")
            || RETIRED.stream().noneMatch(name -> options.contains("mcaddon." + name))) {
            return options;
        }
        boolean used = PARTS.stream().anyMatch(name -> on(options, name))
            || RETIRED.stream().anyMatch(name -> on(options, name));
        if (!used) PARTS.forEach(name -> options.remove("mcaddon." + name));
        String shadows = on(options, "sunShadows") ? "ultra" : "off";
        String fog = on(options, "volumetricFog") ? "ultra" : "off";
        String reflections = switch (text(options, "reflections")) {
            case "screen_space" -> "ultra";
            case "ray_traced" -> "ray_traced";
            default -> "off";
        };
        boolean visuals = List.of(shadows, fog, reflections).stream().allMatch("ultra"::equals);
        put(options, "graphicsMode", used ? "vibrant_visuals" : "classic");
        put(options, "preferences", visuals ? "visuals" : "custom");
        put(options, "shadowQuality", shadows);
        put(options, "volumetricFogQuality", fog);
        put(options, "reflections", reflections);
        put(options, "blockLightQuality", on(options, "pointLights") ? "point_lights" : "standard");
        RETIRED.forEach(name -> options.remove("mcaddon." + name));
        return options;
    }

    private static boolean on(CompoundTag options, String name) {
        return "true".equals(text(options, name));
    }

    /** A saved value without the quotes `options.txt` writes a string with. */
    private static String text(CompoundTag options, String name) {
        return options.getStringOr("mcaddon." + name, "").replace("\"", "");
    }

    private static void put(CompoundTag options, String name, String value) {
        options.putString("mcaddon." + name, "\"" + value + "\"");
    }
}
