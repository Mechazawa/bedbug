package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

/**
 * The parts of a resource pack Bedrock draws only under Vibrant Visuals, each one a player's own
 * choice.
 *
 * Each is off by default, which matches Bedrock's default graphics. The option is saved in
 * `options.txt` as `mcaddon.<name>` and named by `options.mcaddon.<name>` and its tooltip.
 */
public enum VibrantVisuals {
    COLOUR_GRADING("colourGrading", "colour_grading"),
    SKY_SCATTERING("skyScattering", "sky_scattering"),
    VOLUMETRIC_FOG("volumetricFog", "volumetric_fog"),
    WATER("water", "water", UnderwaterLight::relight),
    PBR("pbr", "pbr"),
    /** Drawn only by the Bedbug Vibrant shader pack, as Java's renderer has no shadow map. */
    SUN_SHADOWS("sunShadows", "sun_shadows"),
    /** Drawn only by the Bedbug Vibrant shader pack, which finds the blocks shedding light in its shadow pass. */
    POINT_LIGHTS("pointLights", "point_lights");

    public final String optionName;
    /** The path of the option's identifier on Sodium's page. */
    public final String sodiumPath;
    public final OptionInstance<Boolean> option;

    VibrantVisuals(String optionName, String sodiumPath) {
        this(optionName, sodiumPath, () -> { });
    }

    VibrantVisuals(String optionName, String sodiumPath, Runnable changed) {
        this.optionName = optionName;
        this.sodiumPath = sodiumPath;
        this.option = OptionInstance.createBoolean(key(),
            OptionInstance.cachedConstantTooltip(Component.translatable(key() + ".tooltip")), false,
            value -> changed.run());
    }

    public String key() {
        return "options.mcaddon." + optionName;
    }

    public boolean on() {
        return option.get();
    }
}
