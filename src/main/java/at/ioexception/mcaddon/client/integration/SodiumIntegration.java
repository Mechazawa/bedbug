package at.ioexception.mcaddon.client.integration;

//? if >=26 {
import at.ioexception.mcaddon.client.render.PaperDoll;
import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.ShadowTexels;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.structure.BooleanOptionBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Adds the paper doll and Vibrant Visuals options to Sodium's video settings, which replace Java's screen. */
public final class SodiumIntegration implements ConfigEntryPoint {
    public static final Identifier PAPER_DOLL = Identifier.fromNamespaceAndPath("mcaddon", "paper_doll");
    public static final Identifier REFLECTIONS = Identifier.fromNamespaceAndPath("mcaddon", "reflections");
    public static final Identifier SHADOW_TEXELS = Identifier.fromNamespaceAndPath("mcaddon", "shadow_texels");
    public static final Identifier OVERRIDE_SHADOW_TEXELS =
        Identifier.fromNamespaceAndPath("mcaddon", "override_shadow_texels");

    @Override
    public void registerConfigLate(ConfigBuilder builder) {
        var group = builder.createOptionGroup()
            .addOption(option(builder, PAPER_DOLL, "options.mcaddon.paperDoll", PaperDoll.OPTION, true));
        for (VibrantVisuals part : VibrantVisuals.values()) {
            group.addOption(option(builder, idOf(part), part.key(), part.option, false));
        }
        group.addOption(builder.createEnumOption(REFLECTIONS, Reflections.class)
            .setName(Component.translatable(Reflections.KEY))
            .setTooltip(Component.translatable(Reflections.KEY + ".tooltip"))
            .setDefaultValue(Reflections.OFF)
            .setElementNameProvider(Reflections::label)
            .setBinding(Reflections.OPTION::set, Reflections.OPTION::get)
            .setStorageHandler(() -> Minecraft.getInstance().options.save()));
        group.addOption(builder.createEnumOption(SHADOW_TEXELS, ShadowTexels.class)
            .setName(Component.translatable(ShadowTexels.KEY))
            .setTooltip(Component.translatable(ShadowTexels.KEY + ".tooltip"))
            .setDefaultValue(ShadowTexels.SIXTEEN)
            .setElementNameProvider(ShadowTexels::label)
            .setBinding(ShadowTexels.OPTION::set, ShadowTexels.OPTION::get)
            .setStorageHandler(() -> Minecraft.getInstance().options.save()));
        group.addOption(option(builder, OVERRIDE_SHADOW_TEXELS, ShadowTexels.OVERRIDE_KEY, ShadowTexels.OVERRIDE,
            false));
        builder.registerOwnModOptions()
            .addPage(builder.createOptionPage()
                .setName(Component.translatable("options.mcaddon.title"))
                .addOptionGroup(group));
    }

    public static Identifier idOf(VibrantVisuals part) {
        return Identifier.fromNamespaceAndPath("mcaddon", part.sodiumPath);
    }

    private static BooleanOptionBuilder option(ConfigBuilder builder, Identifier id, String key,
        OptionInstance<Boolean> option, boolean defaultValue) {
        return builder.createBooleanOption(id)
            .setName(Component.translatable(key))
            .setTooltip(Component.translatable(key + ".tooltip"))
            .setDefaultValue(defaultValue)
            .setBinding(option::set, option::get)
            .setStorageHandler(() -> Minecraft.getInstance().options.save());
    }
}
//?}
