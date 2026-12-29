package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.state.AddonState;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bedrock's mob events: a pillager patrol, a wandering trader and the ender dragon, each switched on
 * or off on its own, and `events_enabled`, which switches every one of them off without forgetting
 * what each was set to.
 *
 * Java states the first two as game rules, which hold whether each happens: an event's rule is on
 * while both the event and `events_enabled` are. Java spawns the dragon the first time the End's
 * fight finds none, with no rule, so the fight asks whether that event is on first. What each event was set to
 * is kept beside the world; a world that never set one starts from the rules it has.
 */
public final class MobEvents {
    private static final String SECTION = "mobEvents";
    private static final String ALL = "events_enabled";
    private static final String PATROLS = "minecraft:pillager_patrols_event";
    private static final String TRADER = "minecraft:wandering_trader_event";
    public static final String DRAGON = "minecraft:ender_dragon_event";

    private final Map<String, Boolean> set = new LinkedHashMap<>();

    MobEvents() {
    }

    private AddonState state;

    /** What the world's events were set to, or what its rules say for a world that never set any. */
    void load(AddonState state, MinecraftServer server) {
        this.state = state;
        JsonElement saved = state == null ? null : state.section(SECTION);
        if (saved != null && saved.isJsonObject()) {
            saved.getAsJsonObject().entrySet()
                .forEach(entry -> set.put(entry.getKey(), entry.getValue().getAsBoolean()));
        }
        set.putIfAbsent(ALL, true);
        set.putIfAbsent(PATROLS, ruleIsOn(server, PlatformCommands.patrolSpawningRule()));
        set.putIfAbsent(TRADER, ruleIsOn(server, PlatformCommands.traderSpawningRule()));
        set.putIfAbsent(DRAGON, true);
    }

    /** An event `/mobevent` does not name is on while `events_enabled` is. */
    public boolean isOn(String event) {
        return set.getOrDefault(ALL, true) && set.getOrDefault(event, true);
    }

    public static void registerCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> mobevent = Commands.literal("mobevent")
            .requires(PlatformCommands.requiring(1));
        // Each event is a literal because its Bedrock name carries a colon, which an unquoted string
        // argument stops at.
        for (String event : List.of(ALL, PATROLS, TRADER, DRAGON)) {
            mobevent.then(Commands.literal(event)
                .executes(command -> ServerSession.of(command.getSource()).mobEvents.query(command.getSource(), event))
                .then(BedrockTree.argument("value", BoolArgumentType.bool())
                    .executes(command -> ServerSession.of(command.getSource()).mobEvents
                        .set(command.getSource(), event, BoolArgumentType.getBool(command, "value")))));
        }
        dispatcher.register(mobevent);
    }

    /** Says whether the event is set on, and returns one when it is. */
    private int query(CommandSourceStack source, String event) {
        boolean on = set.getOrDefault(event, true);
        source.sendSuccess(() -> Component.literal(event + " is " + (on ? "enabled." : "disabled.")), false);
        return on ? 1 : 0;
    }

    private int set(CommandSourceStack source, String event, boolean on) {
        set.put(event, on);
        if (state != null) {
            JsonObject saved = new JsonObject();
            set.forEach(saved::addProperty);
            state.setSection(SECTION, saved);
        }

        MinecraftServer server = source.getServer();
        boolean all = set.get(ALL);
        if (event.equals(ALL) || event.equals(PATROLS)) {
            setRule(server, PlatformCommands.patrolSpawningRule(), all && set.get(PATROLS));
        }
        if (event.equals(ALL) || event.equals(TRADER)) {
            setRule(server, PlatformCommands.traderSpawningRule(), all && set.get(TRADER));
        }
        source.sendSuccess(() -> Component.literal(event + " is now " + (on ? "enabled." : "disabled.")), true);
        return 1;
    }

    private static void setRule(MinecraftServer server, String rule, boolean on) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
            "gamerule " + rule + " " + on);
    }

    /** A boolean rule's value, which Java's own `gamerule` query returns as its result. */
    private static boolean ruleIsOn(MinecraftServer server, String rule) {
        try {
            return PlatformCommands.runJava(server, "gamerule " + rule,
                server.createCommandSourceStack().withSuppressedOutput()) != 0;
        } catch (CommandSyntaxException unknown) {
            return true;
        }
    }
}
