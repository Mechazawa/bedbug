package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.network.Channels;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.report.Compatibility;
import at.ioexception.mcaddon.util.LangText;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/**
 * `/mcaddon`, which says how well each add-on works.
 *
 * A player is given one line per add-on, with a link that opens its report. The console, and anybody
 * who adds `full`, is given the whole text of `packs`, `entities` or `scripts`, which is what tools
 * and tests read.
 */
public final class McAddonCommand {
    private McAddonCommand() {
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("mcaddon")
            .requires(Platform.requiring(1))
            .executes(command -> summary(command.getSource()))
            .then(full("packs", source -> McAddon.packs().report(), source -> 1))
            .then(full("entities", source -> ServerHooks.entitiesReport(), source -> 1))
            .then(full("scripts", source -> ServerHooks.scriptsReport(source.getServer()),
                source -> ServerSession.of(source).scripts() == null ? 0 : 1))
            .then(Commands.literal("report")
                //? if >=26.4 {
                /*.then(Commands.argument("addon", net.minecraft.commands.arguments.StringArgument.word())
                    .suggests(((net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion)
                                (server, command, builder) -> net.minecraft.commands.suggestions.SuggestionContext
                                    .suggest(ActiveAddons.loaded().stream().map(McAddonCommand::keyOf), builder))
                        .toBrigadier())
                *///?} else {
                .then(Commands.argument("addon", StringArgumentType.word())
                    .suggests((command, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                        ActiveAddons.loaded().stream().map(McAddonCommand::keyOf), builder))
                //?}
                    .executes(command -> open(command.getSource(), StringArgumentType.getString(command, "addon"))))));
    }

    /** The whole text to the console or with `full`, and the summary to a player. */
    private static LiteralArgumentBuilder<CommandSourceStack> full(String name,
        Function<CommandSourceStack, List<String>> lines, ToIntFunction<CommandSourceStack> result) {
        return Commands.literal(name)
            .executes(command -> command.getSource().isPlayer() ? summary(command.getSource())
                : print(command.getSource(), lines, result))
            .then(Commands.literal("full").executes(command -> print(command.getSource(), lines, result)));
    }

    private static int print(CommandSourceStack source, Function<CommandSourceStack, List<String>> lines,
        ToIntFunction<CommandSourceStack> result) {
        lines.apply(source).forEach(line -> source.sendSuccess(() -> Component.literal(line), false));
        return result.applyAsInt(source);
    }

    private static int summary(CommandSourceStack source) {
        List<Component> lines = summary(source.getServer());
        lines.forEach(line -> source.sendSuccess(() -> line, false));
        return lines.size();
    }

    /**
     * A line per add-on with its verdict and a link to its report, a line per archive that did not
     * load, and a pointer to the notes no one add-on can be held to.
     */
    public static List<Component> summary(MinecraftServer server) {
        List<Component> lines = new ArrayList<>();
        ActiveAddons.loaded().forEach(addon -> {
            Compatibility report = Compatibility.of(addon, ActiveAddons.active(), server);
            lines.add(Component.literal(report.name() + ": ")
                .append(report.verdict().brief().component().withStyle(report.verdict().level().chat()))
                .append(" ")
                .append(link("mcaddon.report.chat.details", "/mcaddon report " + keyOf(addon),
                    "mcaddon.report.chat.details.hover")));
        });
        McAddon.packs().problems().forEach(problem -> lines.add(
            LangText.of("mcaddon.report.chat.not_loaded", problem).component().withStyle(ChatFormatting.RED)));
        if (lines.isEmpty()) {
            lines.add(LangText.of("mcaddon.report.chat.none").component().withStyle(ChatFormatting.GRAY));
        }
        if (!GapReport.SHARED.isEmpty()) {
            lines.add(LangText.of("mcaddon.report.chat.shared").component().withStyle(ChatFormatting.GRAY)
                .append(" ")
                .append(link("mcaddon.report.chat.show", "/mcaddon entities full", "mcaddon.report.chat.show.hover")));
        }
        return lines;
    }

    private static MutableComponent link(String text, String command, String hover) {
        return Platform.clickable(LangText.of(text).component().withStyle(ChatFormatting.AQUA), command,
            LangText.of(hover).component());
    }

    /**
     * Opens the add-on's report on a client that has this mod, built here, where its script runs. Any
     * other source is given the report as text.
     */
    private static int open(CommandSourceStack source, String key) {
        ConvertedPack addon = ActiveAddons.loaded().stream()
            .filter(one -> keyOf(one).equals(key) || one.pack().manifest().uuid().toString().equals(key))
            .findFirst()
            .orElse(null);
        if (addon == null) {
            source.sendFailure(LangText.of("mcaddon.report.chat.unknown", key).component());
            return 0;
        }

        Compatibility report = Compatibility.of(addon, ActiveAddons.active(), source.getServer());
        ServerPlayer player = source.getPlayer();
        if (player != null && Channels.canInstruct(player)) {
            Channels.sendInstruction(player, Compatibility.KIND, report.encode());
        } else {
            report.lines().forEach(line -> source.sendSuccess(() -> Component.literal(line), false));
        }
        return 1;
    }

    /** The add-on's namespace, or its pack uuid where another loaded add-on shares the namespace. */
    static String keyOf(ConvertedPack addon) {
        long sharing = ActiveAddons.loaded().stream().filter(one -> one.namespace().equals(addon.namespace())).count();
        return sharing == 1 ? addon.namespace() : addon.pack().manifest().uuid().toString();
    }
}
