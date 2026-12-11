package at.ioexception.mcaddon.client.integration;

//? if >=26 {
import at.ioexception.mcaddon.client.render.GraphicsMode;
import at.ioexception.mcaddon.client.render.IrisPackSwitch;
import at.ioexception.mcaddon.client.render.OptionChoice;
import at.ioexception.mcaddon.client.render.PaperDoll;
import at.ioexception.mcaddon.client.render.VibrantOptions;
import at.ioexception.mcaddon.client.render.VibrantPack;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.ConfigState;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.OptionBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.OptionGroupBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.OptionPageBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Adds two pages to Sodium's video settings, which replace Java's screen: the paper doll on the
 * Bedrock Add-Ons page, and the Vibrant Visuals options on a page of their own. An option that needs
 * the Bedbug Vibrant shader pack is greyed out while Iris draws with another or none, and asked again
 * each time the screen opens. Every Vibrant Visuals option but Graphics Mode is greyed out while the
 * page has Graphics Mode at Classic. Use Bedbug Vibrant is a box to tick, since Sodium labels an
 * external button "Open".
 */
public final class SodiumIntegration implements ConfigEntryPoint {
    public static final Identifier PAPER_DOLL = id("paper_doll");
    public static final Identifier USE_VIBRANT_PACK = id("use_vibrant_pack");
    private static final Identifier GRAPHICS_MODE = id("graphics_mode");

    @Override
    public void registerConfigLate(ConfigBuilder builder) {
        OptionPageBuilder vibrant = builder.createOptionPage()
            .setName(Component.translatable(VibrantOptions.TITLE))
            .addOptionGroup(builder.createOptionGroup().addOption(builder.createBooleanOption(USE_VIBRANT_PACK)
                .setName(Component.translatable(VibrantOptions.USE_PACK))
                .setTooltip(Component.translatable(VibrantOptions.USE_PACK + ".tooltip"))
                .setDefaultValue(false)
                .setBinding(use -> {
                    if (use) IrisPackSwitch.use();
                }, VibrantPack::chosen)
                .setStorageHandler(() -> { })
                .setEnabledProvider(state -> VibrantPack.irisLoaded() && !VibrantPack.chosen(),
                    ConfigState.UPDATE_ON_REBUILD)));
        for (VibrantOptions.Group group : VibrantOptions.GROUPS) {
            OptionGroupBuilder options = builder.createOptionGroup().setName(Component.translatable(group.key()));
            group.rows().forEach(row -> options.addOption(option(builder, row)));
            vibrant.addOptionGroup(options);
        }
        builder.registerOwnModOptions()
            .addPage(builder.createOptionPage()
                .setName(Component.translatable("options.mcaddon.title"))
                .addOptionGroup(builder.createOptionGroup().addOption(builder.createBooleanOption(PAPER_DOLL)
                    .setName(Component.translatable("options.mcaddon.paperDoll"))
                    .setTooltip(Component.translatable("options.mcaddon.paperDoll.tooltip"))
                    .setDefaultValue(false)
                    .setBinding(PaperDoll.OPTION::set, PaperDoll.OPTION::get)
                    .setStorageHandler(() -> Minecraft.getInstance().options.save()))))
            .addPage(vibrant);
    }

    /** Graphics Mode as chosen on the page, which may not be applied yet. */
    private static boolean vibrant(ConfigState state) {
        return state.readEnumOption(GRAPHICS_MODE, GraphicsMode.class) == GraphicsMode.VIBRANT_VISUALS;
    }

    public static Identifier idOf(VibrantOptions.Row<?> row) {
        return id(row.sodiumPath());
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("mcaddon", path);
    }

    private static OptionBuilder option(ConfigBuilder builder, VibrantOptions.Row<?> row) {
        if (row.initial() instanceof Boolean) return toggle(builder, (VibrantOptions.Row<Boolean>) row);
        return choice(builder, (VibrantOptions.Row) row);
    }

    private static OptionBuilder toggle(ConfigBuilder builder, VibrantOptions.Row<Boolean> row) {
        return builder.createBooleanOption(idOf(row))
            .setName(Component.translatable(row.key()))
            .setTooltip(value -> row.tooltip())
            .setDefaultValue(row.initial())
            .setBinding(row.option()::set, row.option()::get)
            .setStorageHandler(() -> Minecraft.getInstance().options.save())
            .setEnabledProvider(state -> row.need().met(vibrant(state)), ConfigState.UPDATE_ON_REBUILD,
                GRAPHICS_MODE);
    }

    private static <E extends Enum<E> & OptionChoice> OptionBuilder choice(ConfigBuilder builder,
        VibrantOptions.Row<E> row) {
        return builder.createEnumOption(idOf(row), row.initial().getDeclaringClass())
            .setName(Component.translatable(row.key()))
            .setTooltip(value -> row.tooltip())
            .setDefaultValue(row.initial())
            .setElementNameProvider(OptionChoice::label)
            .setBinding(row.option()::set, row.option()::get)
            .setStorageHandler(() -> Minecraft.getInstance().options.save())
            .setEnabledProvider(state -> row.need().met(vibrant(state)), ConfigState.UPDATE_ON_REBUILD,
                GRAPHICS_MODE);
    }
}
//?}
