package at.ioexception.mcaddon.script;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.server.BedrockTree;
import at.ioexception.mcaddon.server.Cheats;
import at.ioexception.mcaddon.server.ServerSession;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
//? if >=26.4 {
/*import at.ioexception.mcaddon.mixin.CommandBoxAccessor;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.ParseBox;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
*///?}
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;

/**
 * The commands a pack's script registers on startup.
 *
 * Bedrock lets a script declare commands and expects them to work from then on. Each goes into the
 * tree a Bedrock line is read against, so `/bedrock tp:command` and a pack's own lines reach it, and
 * into Java's own tree under its namespaced name, so a player types `/tp:command` as in Bedrock.
 * Java names none of its commands with a namespace, so only another mod's command can hold the
 * name, and then the script's command is reached through `/bedrock` alone.
 *
 * The commands last as long as the scripts that declared them, and are put into both trees again
 * each time the game builds its command set, which it does on every data pack reload.
 */
public final class CustomCommands {
    private static volatile List<Declared> declared = List.of();

    private CustomCommands() {
    }

    public static void install(MinecraftServer server, ScriptHost host) {
        String written = host.startup();
        if (written == null) return;

        JsonElement parsed = JsonParser.parseString(written);
        if (!parsed.isJsonArray()) return;

        JsonArray commands = parsed.getAsJsonArray();
        List<Declared> found = new ArrayList<>();
        for (int index = 0; index < commands.size(); index++) {
            Declared command = Declared.tryFrom(host, commands.get(index), index);
            if (command != null) found.add(command);
        }
        declared = List.copyOf(found);
        Cheats cheats = ServerSession.of(server).cheats;
        found.forEach(command -> cheats.declare(command.name(), command.cheatsRequired()));
        if (found.isEmpty()) return;

        BedrockTree tree = BedrockTree.of(server);
        found.forEach(command -> command.addTo(tree, server.getCommands()));
        server.getPlayerList().getPlayers().forEach(server.getCommands()::sendCommands);
        McAddon.LOGGER.info("Registered {} commands a pack's script declared.", found.size());
    }

    /** Puts the declared commands into a command set the game is building again. */
    public static void rebuilt(CommandDispatcher<CommandSourceStack> java, BedrockTree tree) {
        declared.forEach(command -> command.addTo(tree, java));
    }

    /** The scripts that declared the commands have stopped. */
    public static void forget() {
        declared = List.of();
    }

    /** One command as a pack's script declared it, built afresh for each tree it goes into. */
    private record Declared(ScriptHost host, int index, JsonObject command, GapReport gaps) {
        static Declared tryFrom(ScriptHost host, JsonElement element, int index) {
            if (!element.isJsonObject()) return null;
            JsonObject command = element.getAsJsonObject();
            if (Json.text(command, "name", "").isBlank()) return null;

            String pack = Json.text(command, "pack", "");
            GapReport gaps = host.scripted().stream()
                .filter(scripted -> scripted.pack().manifest().uuid().equals(pack))
                .map(scripted -> scripted.pack().gaps())
                .findFirst().orElse(GapReport.SHARED);
            return new Declared(host, index, command, gaps);
        }

        String name() {
            return Json.text(command, "name", "");
        }

        boolean cheatsRequired() {
            return !command.has("cheatsRequired") || command.get("cheatsRequired").getAsBoolean();
        }

        void addTo(BedrockTree tree, CommandDispatcher<CommandSourceStack> java) {
            tree.register(build(false));
            if (java.getRoot().getChild(name()) == null) {
                java.register(build(true));
            } else {
                clashes();
            }
        }

        /** Adds the command to a command set the game has already built. */
        void addTo(BedrockTree tree, Commands built) {
            //? if >=26.4 {
            /*tree.register(build(false));
            CommandDispatcher<CommandSourceStack> alone = new CommandDispatcher<>();
            alone.register(build(true));
            if (!splice(built.parseBox(), ParseBox.fromFullTree(alone))) {
                clashes();
                return;
            }
            splice(built.suggestionBox(), SuggestionBox.fromFullTree(alone));
            *///?} else {
            addTo(tree, built.getDispatcher());
            //?}
        }

        //? if >=26.4 {
        /*/^* Hangs the one command of a converted tree under the root of another of the same kind. ^/
        @SuppressWarnings({"unchecked", "rawtypes"})
        private boolean splice(Object into, Object alone) {
            CommandNode root = ((CommandBoxAccessor) into).mcaddon$dispatcher().getRoot();
            if (root.getChild(name()) != null) return false;
            root.addChild(((CommandBoxAccessor) alone).mcaddon$dispatcher().getRoot().getChild(name()));
            return true;
        }
        *///?}

        private void clashes() {
            gaps.unsupported("command " + name() + " (Java's command tree has a command of that name)");
        }

        /**
         * Every prefix of the argument list past the mandatory ones is executable, which is what
         * makes the optional ones optional without declaring the command several times over.
         */
        private LiteralArgumentBuilder<CommandSourceStack> build(boolean sentToClients) {
            List<JsonObject> mandatory = parameters("mandatory");
            List<JsonObject> all = new ArrayList<>(mandatory);
            all.addAll(parameters("optional"));

            int permission = command.has("permissionLevel") ? command.get("permissionLevel").getAsInt() : 0;
            LiteralArgumentBuilder<CommandSourceStack> literal = Commands.literal(name())
                .requires(PlatformCommands.requiring(permission));
            if (mandatory.isEmpty()) literal = literal.executes(context -> run(context, List.of()));

            ArgumentBuilder<CommandSourceStack, ?> deepest = null;
            for (int at = all.size() - 1; at >= 0; at--) {
                String name = Json.text(all.get(at), "name", "arg" + at);
                String type = Json.text(all.get(at), "type", "String");
                RequiredArgumentBuilder<CommandSourceStack, ?> argument = sentToClients
                    ? Commands.argument(name, sentType(type)) : BedrockTree.argument(name, type(type));

                List<JsonObject> given = all.subList(0, at + 1);
                if (given.size() >= mandatory.size()) argument = argument.executes(context -> run(context, given));
                if (deepest != null) argument = argument.then(deepest);
                deepest = argument;
            }
            return deepest == null ? literal : literal.then(deepest);
        }

        /**
         * Bedrock's parameter types, mapped onto the Brigadier arguments that read the same text. A
         * selector, a block, an item or a location all arrive as text and are resolved by the pack
         * itself, which is closer to Bedrock's behaviour than pre-resolving them would be.
         */
        private static ArgumentType<?> type(String type) {
            return switch (type) {
                case "Boolean" -> BoolArgumentType.bool();
                case "Integer" -> IntegerArgumentType.integer();
                case "Float" -> DoubleArgumentType.doubleArg();
                default -> StringArgumentType.string();
            };
        }

        /** The same arguments as a client is sent them, which from 26.4 are the game's own types. */
        private static ArgumentType<?> sentType(String type) {
            //? if >=26.4 {
            /*return switch (type) {
                case "Boolean" -> BooleanArgument.bool();
                case "Integer" -> IntegerArgument.integer();
                case "Float" -> DoubleArgument.doubleArg();
                default -> StringArgument.string();
            };
            *///?} else {
            return type(type);
            //?}
        }

        private int run(CommandContext<CommandSourceStack> context, List<JsonObject> given) {
            JsonObject origin = new JsonObject();
            origin.addProperty("type", context.getSource().getEntity() == null ? "Server" : "Entity");
            if (context.getSource().getEntity() == null) {
                origin.add("entity", com.google.gson.JsonNull.INSTANCE);
            } else {
                origin.addProperty("entity", context.getSource().getEntity().getStringUUID());
            }

            JsonArray arguments = new JsonArray();
            given.stream()
                .map(parameter -> context.getArgument(Json.text(parameter, "name", ""), Object.class))
                .forEach(value -> {
                    if (value instanceof Boolean flag) {
                        arguments.add(flag);
                    } else if (value instanceof Number number) {
                        arguments.add(number);
                    } else {
                        arguments.add(String.valueOf(value));
                    }
                });

            JsonObject outcome = host.runCommand(index, origin.toString(), arguments.toString());
            String message = Json.text(outcome, "message", "");
            if (!message.isBlank()) {
                context.getSource().sendSuccess(() -> Component.literal(message), false);
            }
            return outcome.has("status") && outcome.get("status").getAsInt() == 0 ? 1 : 0;
        }

        private List<JsonObject> parameters(String key) {
            List<JsonObject> parameters = new ArrayList<>();
            for (JsonElement element : Json.list(command, key)) {
                if (element.isJsonObject()) parameters.add(element.getAsJsonObject());
            }
            return parameters;
        }
    }
}
