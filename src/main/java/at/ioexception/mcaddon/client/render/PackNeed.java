package at.ioexception.mcaddon.client.render;

import net.minecraft.ChatFormatting;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/**
 * What an option needs to show anything: nothing, Graphics Mode at Vibrant Visuals, or that and Iris
 * drawing with the Bedbug Vibrant shader pack. An option whose need is not met is shown greyed out,
 * its tooltip naming what is missing.
 */
public enum PackNeed {
    NONE,
    VIBRANT_MODE,
    VIBRANT_PACK;

    public boolean met() {
        return met(GraphicsMode.vibrant());
    }

    /** Whether the need is met with Graphics Mode at Vibrant Visuals or not, as `vibrant` says. */
    public boolean met(boolean vibrant) {
        return this == NONE || vibrant && (this == VIBRANT_MODE || VibrantPack.chosen());
    }

    /** The option's own tooltip, after the line naming what is missing where something is. */
    public Component describe(String key) {
        return describe(Component.translatable(key + ".tooltip"));
    }

    /** `own`, after the line naming what is missing where something is. */
    public Component describe(Component own) {
        if (met()) return own;
        String missing = !GraphicsMode.vibrant() ? "options.mcaddon.needsVibrantMode"
            : VibrantPack.irisLoaded() ? "options.mcaddon.needsVibrantPack" : "options.mcaddon.needsIris";
        return Component.translatable(missing).append("\n\n").append(own);
    }

    /**
     * One grey line over a group of options with this need, saying what the shader pack needs, or
     * null when nothing is missing or Graphics Mode at Classic is what greys them out.
     */
    public Component missingForGroup() {
        if (this != VIBRANT_PACK || met() || !GraphicsMode.vibrant()) return null;
        String missing = VibrantPack.irisLoaded() ? "options.mcaddon.needsVibrantPack.group"
            : "options.mcaddon.needsIris.group";
        return Component.translatable(missing).withStyle(ChatFormatting.GRAY);
    }

    public <T> OptionInstance.TooltipSupplier<T> tooltip(String key) {
        return value -> Tooltip.create(describe(key));
    }
}
