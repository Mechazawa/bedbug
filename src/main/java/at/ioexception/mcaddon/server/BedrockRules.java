package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.network.Channels;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.script.ScriptHost;
import at.ioexception.mcaddon.state.AddonState;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Bedrock's game rules Java keeps no rule of its own for, kept beside the world and acted on here.
 *
 * Two are the server's. `recipesUnlock` off stops a recipe being unlocked as a player collects what
 * it takes, which Java does by an advancement per recipe whose reward is the recipe, so a reward
 * stops handing recipes out while the rule is off; `/recipe` still gives them. `respawnBlocksExplode`
 * off leaves a bed or a respawn anchor used where it cannot hold a spawn standing, where Java would
 * blow it up.
 *
 * Five are a client's, sent to every player: coordinates and the day count drawn at the top left of
 * the screen, a toast for each recipe unlocked, the lines naming what an item may break or be placed
 * on, and the dust a border block sends up and down its column.
 */
public final class BedrockRules {
    public static final String KIND = "rules";

    public static final String RECIPES_UNLOCK = "recipesUnlock";
    public static final String RESPAWN_BLOCKS_EXPLODE = "respawnBlocksExplode";
    public static final String SHOW_BORDER_EFFECT = "showBorderEffect";
    public static final String SHOW_COORDINATES = "showCoordinates";
    public static final String SHOW_DAYS_PLAYED = "showDaysPlayed";
    public static final String SHOW_RECIPE_MESSAGES = "showRecipeMessages";
    public static final String SHOW_TAGS = "showTags";

    private static final String SECTION = "bedrockRules";

    /**
     * Each rule and what a world starts with. A world shows no coordinates and no day count until a
     * pack asks, which keeps a Java world looking the way it does without one.
     */
    private static final Map<String, Boolean> DEFAULTS = Map.of(
        RECIPES_UNLOCK, true, RESPAWN_BLOCKS_EXPLODE, true, SHOW_BORDER_EFFECT, true, SHOW_COORDINATES, false,
        SHOW_DAYS_PLAYED, false, SHOW_RECIPE_MESSAGES, true, SHOW_TAGS, true);

    /**
     * The rules both editions have, under the name {@link Platform} looks one up by.
     *
     * Bedrock writes a rule name in lower case and Java's parser is case sensitive, so the lookup is
     * by the lower-cased form and this list turns it back into a name. Which name that is differs
     * between the supported versions, which is why the answer comes from `Platform` rather than from
     * here. Every rule listed exists on all four, so a function carrying one loads everywhere.
     */
    private static final Set<String> RULES_JAVA_SHARES = Set.of(
        "commandBlockOutput", "doDayLightCycle", "doEntityDrops", "doFireTick", "doImmediateRespawn",
        "doInsomnia", "doLimitedCrafting", "doMobLoot", "doMobSpawning", "doTileDrops",
        "doWeatherCycle", "drowningDamage", "fallDamage", "fireDamage", "freezeDamage",
        "keepInventory", "maxCommandChainLength", "mobGriefing", "naturalRegeneration",
        "playersSleepingPercentage", "randomTickSpeed", "sendCommandFeedback", "showDeathMessages",
        "spawnRadius", "tntExplosionDropDecay");

    /**
     * Rules only the newer supported versions of Java have.
     *
     * `Platform` answers with a name or with nothing, so a function setting one of these translates
     * where the rule exists and loses that line, named, where it does not.
     */
    private static final Set<String> RULES_NEWER_JAVA_HAS = Set.of(
        "commandBlocksEnabled", "playerWaypoints", "projectilesCanBreakBlocks", "pvp",
        "tntExplodes");

    /**
     * Bedrock rules whose limit Java keeps under another Bedrock rule's name.
     *
     * Bedrock caps the commands one function runs apart from the commands one chain of command
     * blocks runs. Java's one rule caps both, so a function raising or lowering either limit moves
     * the same Java rule.
     */
    private static final Map<String, String> RULES_JAVA_FOLDS =
        Map.of("functionCommandLimit", "maxCommandChainLength");

    /**
     * Bedrock rules Java has nothing to answer with, each reported when a function sets it.
     * `invisibleArmor` lets each player hide their own armour with a button in Bedrock's inventory
     * screen, which Java's inventory has no counterpart for.
     */
    private static final Set<String> RULES_BEDROCK_ONLY = Set.of("invisibleArmor");

    private static final Map<String, String> GAME_RULES = byLowerCase();

    /** The Bedrock rules Java has a rule for, as Java names them by the lower-cased Bedrock name. */
    private static Map<String, String> byLowerCase() {
        Map<String, String> byLowerCase = new LinkedHashMap<>();
        Stream.of(RULES_JAVA_SHARES, RULES_NEWER_JAVA_HAS, DEFAULTS.keySet()).flatMap(Set::stream)
            .forEach(name -> byLowerCase.put(name.toLowerCase(Locale.ROOT), name));
        RULES_JAVA_FOLDS.forEach((bedrock, java) -> byLowerCase.put(bedrock.toLowerCase(Locale.ROOT), java));
        return Map.copyOf(byLowerCase);
    }

    /**
     * The rule a Bedrock name reaches, under the name `Platform` looks one up by.
     *
     * A name reaching no rule comes back as it was, so the lookup it is handed to answers nothing.
     */
    public static String gameRuleFor(String bedrock) {
        return GAME_RULES.getOrDefault(bedrock.toLowerCase(Locale.ROOT), bedrock);
    }

    /** Every rule a Bedrock name reaches, which is the set a change can be reported under. */
    public static Collection<String> gameRuleNames() {
        return GAME_RULES.values();
    }

    /** The rule a Bedrock name in any case reaches, or null where it reaches none. */
    public static String bedrockName(String written) {
        return GAME_RULES.get(written.toLowerCase(Locale.ROOT));
    }

    public static boolean heldHere(String rule) {
        return DEFAULTS.containsKey(rule);
    }

    public static boolean bedrockOnly(String written) {
        return RULES_BEDROCK_ONLY.stream().anyMatch(written::equalsIgnoreCase);
    }

    private final Map<String, Boolean> set = new LinkedHashMap<>();

    BedrockRules() {
    }

    private AddonState state;

    void load(AddonState state) {
        this.state = state;
        JsonElement saved = state == null ? null : state.section(SECTION);
        if (saved != null && saved.isJsonObject()) {
            saved.getAsJsonObject().entrySet().stream()
                .filter(entry -> DEFAULTS.containsKey(entry.getKey()))
                .forEach(entry -> set.put(entry.getKey(), entry.getValue().getAsBoolean()));
        }
    }

    public boolean on(String rule) {
        return set.getOrDefault(rule, DEFAULTS.getOrDefault(rule, false));
    }

    /** The rule's value as text, or null for a name this does not hold, whatever case it is written in. */
    public String value(String written) {
        String rule = named(written);
        return rule == null ? null : String.valueOf(on(rule));
    }

    /** Sets a rule by a name in any case, answering false for a name this does not hold. */
    public boolean set(MinecraftServer server, String written, String value) {
        String rule = named(written);
        if (rule == null) return false;
        set(server, rule, Boolean.parseBoolean(value));
        return true;
    }

    public static void registerCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> gamerule = Commands.literal("gamerule")
            .requires(PlatformCommands.requiring(1));
        for (String rule : DEFAULTS.keySet()) {
            gamerule.then(Commands.literal(rule)
                .executes(command -> {
                    boolean on = ServerSession.of(command.getSource()).rules.on(rule);
                    command.getSource().sendSuccess(() -> Component.literal(rule + " = " + on), false);
                    return on ? 1 : 0;
                })
                .then(BedrockTree.argument("value", BoolArgumentType.bool())
                    .executes(command -> {
                        boolean on = BoolArgumentType.getBool(command, "value");
                        ServerSession.of(command.getSource()).rules.set(command.getSource().getServer(), rule, on);
                        command.getSource().sendSuccess(() -> Component.literal("Game rule " + rule
                            + " has been updated to " + on), true);
                        return 1;
                    })));
        }
        dispatcher.register(gamerule);
    }

    /** Tells a player arriving what the client rules are. */
    void joined(ServerPlayer player) {
        Channels.sendInstruction(player, KIND, clientRules());
    }

    private void set(MinecraftServer server, String rule, boolean on) {
        set.put(rule, on);
        if (state != null) {
            JsonObject saved = new JsonObject();
            set.forEach(saved::addProperty);
            state.setSection(SECTION, saved);
        }

        String rules = clientRules();
        server.getPlayerList().getPlayers().forEach(player -> Channels.sendInstruction(player, KIND, rules));

        ScriptHost scripts = ServerSession.of(server).scripts();
        if (scripts != null) {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("rule", rule);
            fields.put("value", on);
            scripts.raiseWorldEvent("gameRuleChange", fields);
        }
    }

    private String clientRules() {
        JsonObject rules = new JsonObject();
        for (String rule : new String[] {
            SHOW_BORDER_EFFECT, SHOW_COORDINATES, SHOW_DAYS_PLAYED, SHOW_RECIPE_MESSAGES, SHOW_TAGS}) {
            rules.addProperty(rule, on(rule));
        }
        return rules.toString();
    }

    private static String named(String written) {
        return DEFAULTS.keySet().stream().filter(rule -> rule.equalsIgnoreCase(written)).findFirst().orElse(null);
    }
}
