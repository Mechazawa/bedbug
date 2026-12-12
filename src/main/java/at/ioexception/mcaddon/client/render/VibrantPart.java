package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;

/**
 * The parts of Vibrant Visuals Bedrock always draws in that mode, each of which a player may turn off
 * here. On by default; none draws while the graphics mode is Classic. The option is saved in
 * `options.txt` as `mcaddon.<name>`.
 */
public enum VibrantPart {
    COLOUR_GRADING("colourGrading", PackNeed.VIBRANT_MODE),
    SKY_SCATTERING("skyScattering", PackNeed.VIBRANT_MODE),
    WATER("water", PackNeed.VIBRANT_PACK, UnderwaterLight::relight),
    PBR("pbr", PackNeed.VIBRANT_PACK);

    public final String optionName;
    public final PackNeed need;
    public final OptionInstance<Boolean> option;

    VibrantPart(String optionName, PackNeed need) {
        this(optionName, need, () -> { });
    }

    VibrantPart(String optionName, PackNeed need, Runnable changed) {
        this.optionName = optionName;
        this.need = need;
        this.option = OptionInstance.createBoolean(key(), need.tooltip(key()), true, value -> changed.run());
    }

    public String key() {
        return "options.mcaddon." + optionName;
    }
}
