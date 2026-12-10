package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

/**
 * The parts of Vibrant Visuals Bedrock always draws in that mode, each of which a player may turn off
 * here. On by default; none draws while the graphics mode is Classic. The option is saved in
 * `options.txt` as `mcaddon.<name>`.
 */
public enum VibrantPart {
    COLOUR_GRADING("colourGrading"),
    SKY_SCATTERING("skyScattering"),
    WATER("water", UnderwaterLight::relight),
    PBR("pbr");

    public final String optionName;
    public final OptionInstance<Boolean> option;

    VibrantPart(String optionName) {
        this(optionName, () -> { });
    }

    VibrantPart(String optionName, Runnable changed) {
        this.optionName = optionName;
        this.option = OptionInstance.createBoolean(key(), PackNeed.NONE.tooltip(key()), true,
            value -> changed.run());
    }

    public String key() {
        return "options.mcaddon." + optionName;
    }
}
