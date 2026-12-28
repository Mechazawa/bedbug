package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

/**
 * The cells a block's face is cut into along each side for the sun's shadows, which the Bedbug Vibrant
 * shader pack snaps a blocky shadow's edge to where no active pack's `texel_size` says, 16 by default
 * as Bedrock's own. {@link #OVERRIDE} has it replace a pack's `texel_size` too. The pack's
 * `shadow_style` still decides whether shadows are blocky.
 */
public enum ShadowTexels implements OptionChoice {
    FOUR(4),
    EIGHT(8),
    SIXTEEN(16),
    THIRTY_TWO(32),
    SIXTY_FOUR(64);

    public static final String KEY = "options.mcaddon.shadowTexels";
    public static final OptionInstance<ShadowTexels> OPTION = OptionChoice.option(KEY,
        PackNeed.VIBRANT_PACK.tooltip(KEY), values(), SIXTEEN, value -> { });

    public static final String OVERRIDE_KEY = "options.mcaddon.overrideShadowTexels";
    public static final OptionInstance<Boolean> OVERRIDE = OptionChoice.toggle(OVERRIDE_KEY,
        PackNeed.VIBRANT_PACK.tooltip(OVERRIDE_KEY), false, value -> { });

    public final int texels;

    ShadowTexels(int texels) {
        this.texels = texels;
    }

    @Override
    public String getSerializedName() {
        return String.valueOf(texels);
    }

    @Override
    public Component label() {
        return Component.literal(String.valueOf(texels));
    }
}
