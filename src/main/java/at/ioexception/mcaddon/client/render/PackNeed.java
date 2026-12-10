package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/**
 * What an option needs to show anything: nothing, or Iris drawing with the Bedbug Vibrant shader pack.
 * An option whose need is not met is shown greyed out, its tooltip naming what is missing.
 */
public enum PackNeed {
    NONE,
    VIBRANT_PACK;

    public boolean met() {
        return this == NONE || VibrantPack.chosen();
    }

    /** The option's own tooltip, after the line naming what is missing where something is. */
    public Component describe(String key) {
        Component own = Component.translatable(key + ".tooltip");
        if (met()) return own;
        String missing = VibrantPack.irisLoaded() ? "options.mcaddon.needsVibrantPack" : "options.mcaddon.needsIris";
        return Component.translatable(missing).append("\n\n").append(own);
    }

    public <T> OptionInstance.TooltipSupplier<T> tooltip(String key) {
        return value -> Tooltip.create(describe(key));
    }
}
