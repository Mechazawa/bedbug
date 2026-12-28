package at.ioexception.mcaddon.client.integration;

//? if >=26 {
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.render.GraphicsMode;
import at.ioexception.mcaddon.client.render.IrisPackSwitch;
import at.ioexception.mcaddon.client.render.OptionChoice;
import at.ioexception.mcaddon.client.render.PackNeed;
import at.ioexception.mcaddon.client.render.PaperDoll;
import at.ioexception.mcaddon.client.render.VibrantOptions;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.client.screen.DownloadProgressScreen;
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
 * Display page, and the Vibrant Visuals options on a page of their own, Use Bedbug Vibrant under the
 * mode and Retry Downloads at the end. An option that needs
 * the Bedbug Vibrant shader pack is greyed out while Iris draws with another or none, and asked again
 * each time the screen opens. Every Vibrant Visuals option but Graphics Mode is greyed out while the
 * page has Graphics Mode at Classic. Use Bedbug Vibrant is a box to tick, since Sodium labels an
 * external button "Open". Retry Downloads is an external button, since it opens the download screen.
 */
public final class SodiumIntegration implements ConfigEntryPoint {
    public static final Identifier PAPER_DOLL = id("paper_doll");
    public static final Identifier USE_VIBRANT_PACK = id("use_vibrant_pack");
    public static final Identifier RETRY_DOWNLOADS = id("retry_downloads");
    private static final Identifier GRAPHICS_MODE = id("graphics_mode");

    @Override
    public void registerConfigLate(ConfigBuilder builder) {
        OptionPageBuilder vibrant = builder.createOptionPage().setName(Component.translatable(VibrantOptions.TITLE));
        for (VibrantOptions.Group group : VibrantOptions.GROUPS) {
            OptionGroupBuilder options = builder.createOptionGroup().setName(Component.translatable(group.key()));
            group.rows().forEach(row -> options.addOption(option(builder, row)));
            if (group == VibrantOptions.GROUPS.getFirst()) options.addOption(usePack(builder));
            if (group == VibrantOptions.GROUPS.getLast()) options.addOption(retryDownloads(builder));
            vibrant.addOptionGroup(options);
        }
        builder.registerOwnModOptions()
            .addPage(builder.createOptionPage()
                .setName(Component.translatable("options.mcaddon.group.display"))
                .addOptionGroup(builder.createOptionGroup().addOption(builder.createBooleanOption(PAPER_DOLL)
                    .setName(Component.translatable("options.mcaddon.paperDoll"))
                    .setTooltip(Component.translatable("options.mcaddon.paperDoll.tooltip"))
                    .setDefaultValue(false)
                    .setBinding(PaperDoll.OPTION::set, PaperDoll.OPTION::get)
                    .setStorageHandler(() -> Minecraft.getInstance().options.save()))))
            .addPage(vibrant);
    }

    private static OptionBuilder usePack(ConfigBuilder builder) {
        return builder.createBooleanOption(USE_VIBRANT_PACK)
            .setName(Component.translatable(VibrantOptions.USE_PACK))
            .setTooltip(Component.translatable(VibrantOptions.USE_PACK + ".tooltip"))
            .setDefaultValue(false)
            .setBinding(use -> {
                if (use) IrisPackSwitch.use();
            }, VibrantPack::chosen)
            .setStorageHandler(() -> { })
            .setEnabledProvider(state -> VibrantPack.irisLoaded() && !VibrantPack.chosen(),
                ConfigState.UPDATE_ON_REBUILD);
    }

    private static OptionBuilder retryDownloads(ConfigBuilder builder) {
        return builder.createExternalButtonOption(RETRY_DOWNLOADS)
            .setName(Component.translatable(VibrantOptions.RETRY_DOWNLOADS))
            .setTooltip(Component.translatable(VibrantOptions.RETRY_DOWNLOADS + ".tooltip"))
            .setScreenConsumer(DownloadProgressScreen::retryFailed)
            .setEnabledProvider(state -> MojangDownload.anyFailed(), ConfigState.UPDATE_ON_REBUILD);
    }

    /**
     * Whether an option is enabled with the page as it stands, Graphics Mode as chosen there though not
     * applied yet. An option needing nothing reads no other option, since Sodium allows reading only
     * the options declared in {@link #dependencies}.
     */
    private static boolean enabled(VibrantOptions.Row<?> row, ConfigState state) {
        return row.need() == PackNeed.NONE
            || row.need().met(state.readEnumOption(GRAPHICS_MODE, GraphicsMode.class) == GraphicsMode.VIBRANT_VISUALS);
    }

    /** What an option's greying out follows: a rebuild, and Graphics Mode for an option needing anything. */
    private static Identifier[] dependencies(VibrantOptions.Row<?> row) {
        return row.need() == PackNeed.NONE ? new Identifier[] {ConfigState.UPDATE_ON_REBUILD}
            : new Identifier[] {ConfigState.UPDATE_ON_REBUILD, GRAPHICS_MODE};
    }

    public static Identifier idOf(VibrantOptions.Row<?> row) {
        return id(row.sodiumPath());
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("mcaddon", path);
    }

    // A row whose initial value is no Boolean holds an OptionChoice enum, which Row<?> cannot state.
    @SuppressWarnings({"unchecked", "rawtypes"})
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
            .setEnabledProvider(state -> enabled(row, state), dependencies(row));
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
            .setEnabledProvider(state -> enabled(row, state), dependencies(row));
    }
}
//?}
