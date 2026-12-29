package at.ioexception.mcaddon.platform;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
//? if >=26 {
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;
//?}

import java.util.List;

/** The calls about commands, permissions, game rules and the scoreboard whose spelling differs between versions. */
public final class PlatformCommands {
    private PlatformCommands() {
    }

    public static CommandSourceStack commandSourceOf(Entity entity, ServerLevel level) {
        //? if >=26 {
        return entity.createCommandSourceStackForNameResolution(level);
        //?} else {
        /*return entity.createCommandSourceStack();
        *///?}
    }

    /**
     * The source with exactly the authority Java runs a function with (level 2).
     *
     * A command a pack's entity, block, dialogue or script runs is one the pack wrote, the way a
     * function is, so it runs at that level whatever the player or mob behind it holds: raised from
     * none, lowered from an operator's.
     */
    public static CommandSourceStack withFunctionPermission(CommandSourceStack source) {
        //? if >=26 {
        return source.withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER);
        //?} else {
        /*return source.withPermission(2);
        *///?}
    }

    /** Java's default for both the commands one run may queue and the forks one command may make. */
    private static final int COMMAND_LIMIT = 65536;

    /**
     * Runs a parsed line to its end before returning, functions it calls included, and answers what
     * it returned.
     *
     * From 1.20.3 a command runs inside an execution context, and the dispatcher alone refuses a
     * `function`. The server's own context runs a line queued while another command is running only
     * once that command is done, so the line gets a context of its own. A failure there reaches the
     * source as a message rather than being thrown, so the source has to be one that hears it.
     */
    public static int runToEnd(ReadLine read) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        //? if >=1.21 {
        var chain = com.mojang.brigadier.context.ContextChain.tryFlatten(read.parsed().getContext().build(read.line()))
            .orElseThrow(() -> com.mojang.brigadier.exceptions.CommandSyntaxException.BUILT_IN_EXCEPTIONS
                .dispatcherUnknownCommand().createWithContext(read.parsed().getReader()));
        return runToEnd(chain, read.line(), read.source());
        //?} else {
        /*return read.source().getServer().getCommands().getDispatcher().execute(read.parsed());
        *///?}
    }

    /** What Java's own tree returns for a line, run to its end as this source. */
    public static int runJava(net.minecraft.server.MinecraftServer server, String line, CommandSourceStack source)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        //? if >=26.4 {
        /*return runToEnd(server.getCommands().parseBox().parse(line, net.minecraft.commands.ParseContext.of(source))
            .unpack(), line, source);
        *///?} else {
        return server.getCommands().getDispatcher().execute(line, source);
        //?}
    }

    //? if >=1.21 {
    private static int runToEnd(com.mojang.brigadier.context.ContextChain<CommandSourceStack> chain, String line,
        CommandSourceStack source) {
        int[] returned = {0};
        CommandSourceStack counted = source.withCallback((success, result) -> returned[0] += success ? result : 0);
        try (net.minecraft.commands.execution.ExecutionContext<CommandSourceStack> context =
            new net.minecraft.commands.execution.ExecutionContext<>(COMMAND_LIMIT, COMMAND_LIMIT,
                net.minecraft.util.profiling.InactiveProfiler.INSTANCE)) {
            net.minecraft.commands.execution.ExecutionContext.queueInitialCommandExecution(context, line, chain,
                counted, net.minecraft.commands.CommandResultCallback.EMPTY);
            context.runCommandQueue();
        }
        return returned[0];
    }
    //?}

    /**
     * A line read against a tree other than the one the command reading it sits in.
     *
     * From 26.4 the parsed context holds what the line was parsed for rather than the source, so the
     * source it runs as is kept beside it.
     */
    public interface ReadLine {
        com.mojang.brigadier.ParseResults<CommandSourceStack> parsed();

        CommandSourceStack source();

        String line();

        /** Asked once the line, and everything it started, has run. */
        void finish();
    }

    @FunctionalInterface
    public interface LineReader {
        /**
         * Null for a line with nothing in it to run.
         *
         * `topLevel` is whether the command is the one a chat line or a command block started, as
         * against a line of a function. From 1.20.3 a function's lines run one frame deeper; before
         * that nothing tells them apart and it is always false.
         */
        ReadLine read(com.mojang.brigadier.context.CommandContext<CommandSourceStack> command,
            CommandSourceStack source, boolean topLevel) throws com.mojang.brigadier.exceptions.CommandSyntaxException;
    }

    /**
     * A command that reads a line of its own and runs it as part of itself.
     *
     * From 1.20.3 the line is queued on the execution the command is part of, which keeps the
     * command limit, the depth a function call may reach and `execute store` working across it, and
     * a function the line calls runs inside the same execution rather than one of its own. Before
     * that a command runs to its end on the spot, and a function a running function calls is queued
     * by the function manager itself.
     */
    public static com.mojang.brigadier.Command<CommandSourceStack> runningLine(LineReader reader) {
        //? if >=1.21 {
        return new RunningLine(reader);
        //?} else {
        /*return command -> {
            ReadLine read = reader.read(command, command.getSource(), false);
            if (read == null) return 0;
            try {
                return runToEnd(read);
            } finally {
                read.finish();
            }
        };
        *///?}
    }

    //? if >=1.21 {
    private static final class RunningLine
        extends net.minecraft.commands.execution.CustomCommandExecutor.WithErrorHandling<CommandSourceStack>
        implements net.minecraft.commands.execution.CustomCommandExecutor.CommandAdapter<CommandSourceStack> {
        private final LineReader reader;

        private RunningLine(LineReader reader) {
            this.reader = reader;
        }

        @Override
        protected void runGuarded(CommandSourceStack sender,
            com.mojang.brigadier.context.ContextChain<CommandSourceStack> step,
            net.minecraft.commands.execution.ChainModifiers modifiers,
            net.minecraft.commands.execution.ExecutionControl<CommandSourceStack> output)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
            ReadLine read = reader.read(step.getTopContext().copyFor(sender), sender,
                output.currentFrame().depth() == 0);
            if (read == null) return;

            com.mojang.brigadier.context.ContextChain<CommandSourceStack> chain;
            try {
                chain = com.mojang.brigadier.context.ContextChain
                    .tryFlatten(read.parsed().getContext().build(read.line()))
                    .orElseThrow(() -> com.mojang.brigadier.exceptions.CommandSyntaxException.BUILT_IN_EXCEPTIONS
                        .dispatcherUnknownCommand().createWithContext(read.parsed().getReader()));
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException unfinished) {
                read.finish();
                throw unfinished;
            }
            output.queueNext(new net.minecraft.commands.execution.tasks.BuildContexts.Continuation<>(read.line(),
                chain, modifiers, sender, List.of(sender)));
            output.queueNext((context, frame) -> read.finish());
        }
    }
    //?}

    public static GameType gameMode(ServerPlayer player) {
        //? if >=26 {
        return player.gameMode();
        //?} else {
        /*return player.gameMode.getGameModeForPlayer();
        *///?}
    }

    /**
     * Whether a summon refuses this type while the difficulty is peaceful, as Bedrock's does.
     *
     * 26 asks the type itself; before that the types Java removes on peaceful are its monsters.
     */
    public static boolean refusedInPeaceful(EntityType<?> type, ServerLevel level) {
        if (level.getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL) return false;
        //? if >=26 {
        return !type.isAllowedInPeaceful();
        //?} else {
        /*return type.getCategory() == net.minecraft.world.entity.MobCategory.MONSTER;
        *///?}
    }

    /** A player's own entry in the operator list, made or taken away. */
    public static void setOperator(net.minecraft.server.MinecraftServer server, ServerPlayer player,
        boolean operator) {
        //? if >=26 {
        if (operator) server.getPlayerList().op(player.nameAndId());
        else server.getPlayerList().deop(player.nameAndId());
        //?} else {
        /*if (operator) server.getPlayerList().op(player.getGameProfile());
        else server.getPlayerList().deop(player.getGameProfile());
        *///?}
    }

    public static boolean isOperator(net.minecraft.server.MinecraftServer server, ServerPlayer player) {
        //? if >=26 {
        return server.getPlayerList().isOp(player.nameAndId());
        //?} else {
        /*return server.getPlayerList().isOp(player.getGameProfile());
        *///?}
    }

    /** Whether the player is the one whose single player world this server is, cheats or none. */
    public static boolean isHost(net.minecraft.server.MinecraftServer server, ServerPlayer player) {
        //? if >=26 {
        return server.isSingleplayerOwner(player.nameAndId());
        //?} else {
        /*return server.isSingleplayerOwner(player.getGameProfile());
        *///?}
    }

    /** Whether a bed used here blows up rather than letting anybody sleep, which 26 asks the dimension. */
    public static boolean bedExplodes(Level level, net.minecraft.core.BlockPos pos) {
        //? if >=26.3 {
        /*return level.environmentAttributes()
            .getValue(net.minecraft.world.attribute.EnvironmentAttributes.BED_RULE, pos).destroyOnUse();
        *///?} elif >=26 {
        return level.environmentAttributes()
            .getValue(net.minecraft.world.attribute.EnvironmentAttributes.BED_RULE, pos).explodes();
        //?} else {
        /*return !net.minecraft.world.level.block.BedBlock.canSetSpawn(level);
        *///?}
    }

    /**
     * A game rule, by the name Bedrock calls it, as text.
     *
     * Null for a name Java has nothing that means the same as, such as whether coordinates are
     * shown, which is what lets a pack be told the rule went unanswered instead of reading a
     * default that was never Java's.
     */
    public static String gameRule(net.minecraft.server.MinecraftServer server, String bedrock) {
        //? if >=26 {
        GameRules rules = server.getGameRules();
        if (bedrock.equals("doFireTick")) {
            return String.valueOf(rules.get(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER) != 0);
        }

        GameRule<?> rule = rule(bedrock);
        return rule == null ? null : rules.getAsString(rule);
        //?} else {
        /*net.minecraft.world.level.GameRules rules = server.getGameRules();
        net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.BooleanValue> flag =
            flagRule(bedrock);
        if (flag != null) return rules.getRule(flag).serialize();

        net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.IntegerValue> count =
            countRule(bedrock);
        return count == null ? null : rules.getRule(count).serialize();
        *///?}
    }

    /**
     * The name Java's own `gamerule` command knows a rule by, or null when Java has no such rule.
     *
     * The two editions agree on which rules exist far more than on what to call them, and 26 renamed
     * Java's own set again, so the name has to be asked for rather than written down.
     */
    public static String gameRuleName(String bedrock) {
        //? if >=26 {
        if (bedrock.equals("doFireTick")) return GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER.id();
        if (bedrock.equals("playerWaypoints")) return GameRules.LOCATOR_BAR.id();

        GameRule<?> rule = rule(bedrock);
        return rule == null ? null : rule.id();
        //?} else {
        /*net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.BooleanValue> flag =
            flagRule(bedrock);
        if (flag != null) return flag.getId();

        net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.IntegerValue> count =
            countRule(bedrock);
        return count == null ? null : count.getId();
        *///?}
    }

    /**
     * The radius Java's own fire rule takes for a Bedrock fire flag, or null where it holds a flag.
     *
     * 26 replaced the rule that switched fire spreading with one naming how far from a player fire
     * spreads at all, so the flag becomes the distance the game ships or none of it.
     */
    public static Integer fireSpreadRadius(boolean spreading) {
        //? if >=26 {
        return spreading ? GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER.defaultValue() : 0;
        //?} else {
        /*return null;
        *///?}
    }

    /**
     * `execute if items`, which asks whether a slot holds an item, or false on 1.20.1, which predates
     * the clause.
     */
    public static boolean testsSlots() {
        //? if >=1.21 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /**
     * The rule that decides whether pillager patrols appear, by the name this version calls it.
     *
     * Bedrock has no game rule for either of these: it switches them through `mobevent`, which is
     * why they are asked for by what they do rather than through the Bedrock name table.
     */
    public static String patrolSpawningRule() {
        //? if >=26 {
        return GameRules.SPAWN_PATROLS.id();
        //?} else {
        /*return net.minecraft.world.level.GameRules.RULE_DO_PATROL_SPAWNING.getId();
        *///?}
    }

    /** The rule that decides whether a wandering trader appears, by the name this version calls it. */
    public static String traderSpawningRule() {
        //? if >=26 {
        return GameRules.SPAWN_WANDERING_TRADERS.id();
        //?} else {
        /*return net.minecraft.world.level.GameRules.RULE_DO_TRADER_SPAWNING.getId();
        *///?}
    }

    /**
     * Writes a game rule, answering whether Java holds one that means the same.
     *
     * Text that does not read as the rule's own type leaves the rule where it was, the way the
     * command does with an argument it cannot parse.
     */
    public static boolean setGameRule(net.minecraft.server.MinecraftServer server, String bedrock,
        String value) {
        //? if >=26 {
        if (bedrock.equals("doFireTick")) {
            server.getGameRules().set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER,
                Boolean.parseBoolean(value)
                    ? GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER.defaultValue() : 0,
                server);
            return true;
        }

        GameRule<?> rule = rule(bedrock);
        if (rule == null) return false;
        assign(server, rule, value);
        return true;
        //?} else {
        /*net.minecraft.world.level.GameRules rules = server.getGameRules();
        net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.BooleanValue> flag =
            flagRule(bedrock);
        if (flag != null) {
            rules.getRule(flag).set(Boolean.parseBoolean(value), server);
            return true;
        }

        net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.IntegerValue> count =
            countRule(bedrock);
        if (count == null) return false;

        Integer parsed = whole(value);
        if (parsed != null) rules.getRule(count).set(parsed, server);
        return true;
        *///?}
    }

    //? if >=26 {
    /**
     * The Java rule a Bedrock rule name means.
     *
     * Bedrock's fire rule is absent because 26 turned it into a radius, which the two callers
     * handle themselves. The rest are named apart from their Bedrock spelling often enough that the
     * table is written out rather than derived.
     */
    private static GameRule<?> rule(String bedrock) {
        return switch (bedrock) {
            case "commandBlockOutput" -> GameRules.COMMAND_BLOCK_OUTPUT;
            case "commandBlocksEnabled" -> GameRules.COMMAND_BLOCKS_WORK;
            case "doDayLightCycle" -> GameRules.ADVANCE_TIME;
            case "doEntityDrops" -> GameRules.ENTITY_DROPS;
            case "doImmediateRespawn" -> GameRules.IMMEDIATE_RESPAWN;
            case "doInsomnia" -> GameRules.SPAWN_PHANTOMS;
            case "doLimitedCrafting" -> GameRules.LIMITED_CRAFTING;
            case "doMobLoot" -> GameRules.MOB_DROPS;
            case "doMobSpawning" -> GameRules.SPAWN_MOBS;
            case "doTileDrops" -> GameRules.BLOCK_DROPS;
            case "doWeatherCycle" -> GameRules.ADVANCE_WEATHER;
            case "drowningDamage" -> GameRules.DROWNING_DAMAGE;
            case "fallDamage" -> GameRules.FALL_DAMAGE;
            case "fireDamage" -> GameRules.FIRE_DAMAGE;
            case "freezeDamage" -> GameRules.FREEZE_DAMAGE;
            case "keepInventory" -> GameRules.KEEP_INVENTORY;
            case "maxCommandChainLength" -> GameRules.MAX_COMMAND_SEQUENCE_LENGTH;
            case "mobGriefing" -> GameRules.MOB_GRIEFING;
            case "naturalRegeneration" -> GameRules.NATURAL_HEALTH_REGENERATION;
            case "playersSleepingPercentage" -> GameRules.PLAYERS_SLEEPING_PERCENTAGE;
            case "projectilesCanBreakBlocks" -> GameRules.PROJECTILES_CAN_BREAK_BLOCKS;
            case "pvp" -> GameRules.PVP;
            case "randomTickSpeed" -> GameRules.RANDOM_TICK_SPEED;
            case "sendCommandFeedback" -> GameRules.SEND_COMMAND_FEEDBACK;
            case "showDeathMessages" -> GameRules.SHOW_DEATH_MESSAGES;
            case "spawnRadius" -> GameRules.RESPAWN_RADIUS;
            case "tntExplodes" -> GameRules.TNT_EXPLODES;
            case "tntExplosionDropDecay" -> GameRules.TNT_EXPLOSION_DROP_DECAY;
            default -> null;
        };
    }

    /** Reads text as the rule's own value type, leaving the rule alone when it does not read. */
    private static <T> void assign(net.minecraft.server.MinecraftServer server, GameRule<T> rule,
        String value) {
        rule.deserialize(value).result()
            .ifPresent(parsed -> server.getGameRules().set(rule, parsed, server));
    }
    //?}

    //? if <26 {
    /*// The Java rule a Bedrock rule name means, among the rules holding a flag.
    private static net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.BooleanValue>
        flagRule(String bedrock) {
        return switch (bedrock) {
            case "commandBlockOutput" -> net.minecraft.world.level.GameRules.RULE_COMMANDBLOCKOUTPUT;
            case "doDayLightCycle" -> net.minecraft.world.level.GameRules.RULE_DAYLIGHT;
            case "doEntityDrops" -> net.minecraft.world.level.GameRules.RULE_DOENTITYDROPS;
            case "doFireTick" -> net.minecraft.world.level.GameRules.RULE_DOFIRETICK;
            case "doImmediateRespawn" -> net.minecraft.world.level.GameRules.RULE_DO_IMMEDIATE_RESPAWN;
            case "doInsomnia" -> net.minecraft.world.level.GameRules.RULE_DOINSOMNIA;
            case "doLimitedCrafting" -> net.minecraft.world.level.GameRules.RULE_LIMITED_CRAFTING;
            case "doMobLoot" -> net.minecraft.world.level.GameRules.RULE_DOMOBLOOT;
            case "doMobSpawning" -> net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING;
            case "doTileDrops" -> net.minecraft.world.level.GameRules.RULE_DOBLOCKDROPS;
            case "doWeatherCycle" -> net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE;
            case "drowningDamage" -> net.minecraft.world.level.GameRules.RULE_DROWNING_DAMAGE;
            case "fallDamage" -> net.minecraft.world.level.GameRules.RULE_FALL_DAMAGE;
            case "fireDamage" -> net.minecraft.world.level.GameRules.RULE_FIRE_DAMAGE;
            case "freezeDamage" -> net.minecraft.world.level.GameRules.RULE_FREEZE_DAMAGE;
            case "keepInventory" -> net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY;
            case "mobGriefing" -> net.minecraft.world.level.GameRules.RULE_MOBGRIEFING;
            case "naturalRegeneration" -> net.minecraft.world.level.GameRules.RULE_NATURAL_REGENERATION;
            case "sendCommandFeedback" -> net.minecraft.world.level.GameRules.RULE_SENDCOMMANDFEEDBACK;
            case "showDeathMessages" -> net.minecraft.world.level.GameRules.RULE_SHOWDEATHMESSAGES;
            case "tntExplosionDropDecay" -> net.minecraft.world.level.GameRules.RULE_TNT_EXPLOSION_DROP_DECAY;
            default -> null;
        };
    }

    // The Java rule a Bedrock rule name means, among the rules holding a count.
    private static net.minecraft.world.level.GameRules.Key<net.minecraft.world.level.GameRules.IntegerValue>
        countRule(String bedrock) {
        return switch (bedrock) {
            case "maxCommandChainLength" -> net.minecraft.world.level.GameRules.RULE_MAX_COMMAND_CHAIN_LENGTH;
            case "playersSleepingPercentage" -> net.minecraft.world.level.GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE;
            case "randomTickSpeed" -> net.minecraft.world.level.GameRules.RULE_RANDOMTICKING;
            case "spawnRadius" -> net.minecraft.world.level.GameRules.RULE_SPAWN_RADIUS;
            default -> null;
        };
    }

    // A count a pack wrote, or null when the text does not read as one.
    private static Integer whole(String value) {
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException unreadable) {
            return null;
        }
    }
    *///?}

    /**
     * One participant's score, or null when they have none on that objective.
     *
     * A score was keyed by a plain name until 1.20.3 and by a score holder after it, so reading one
     * is the only part of the scoreboard that differs between the supported versions.
     */
    public static Integer score(net.minecraft.world.scores.Scoreboard scoreboard,
        net.minecraft.world.scores.Objective objective, String participant) {
        //? if >=1.21 {
        net.minecraft.world.scores.ReadOnlyScoreInfo info = scoreboard.getPlayerScoreInfo(
            net.minecraft.world.scores.ScoreHolder.forNameOnly(participant), objective);
        return info == null ? null : info.value();
        //?} else {
        /*return scoreboard.getPlayerScores(participant).containsKey(objective)
            ? scoreboard.getOrCreatePlayerScore(participant, objective).getScore() : null;
        *///?}
    }

    /** Everyone the scoreboard is tracking, by name. */
    public static String[] scoreboardParticipants(net.minecraft.world.scores.Scoreboard scoreboard) {
        //? if >=1.21 {
        return scoreboard.getTrackedPlayers().stream()
            .map(net.minecraft.world.scores.ScoreHolder::getScoreboardName)
            .toArray(String[]::new);
        //?} else {
        /*return scoreboard.getTrackedPlayers().toArray(String[]::new);
        *///?}
    }

    /**
     * Whether a command source is allowed to run something at a given permission level.
     *
     * Java counted permission in integers until 26 replaced them with a set of named permissions, so
     * Bedrock's ladder is mapped onto whichever the version has: `GameDirectors` and above need more
     * than an ordinary player, and `Any` needs nothing.
     */
    public static boolean allowedAt(CommandSourceStack source, int bedrockLevel) {
        if (bedrockLevel <= 0) return true;
        //? if >=26 {
        return source.permissions().hasPermission(commandLevel(bedrockLevel));
        //?} else {
        /*return source.hasPermission(Math.min(4, bedrockLevel + 1));
        *///?}
    }

    //? if >=26 {
    private static net.minecraft.server.permissions.Permission commandLevel(int bedrockLevel) {
        net.minecraft.server.permissions.PermissionLevel level = switch (bedrockLevel) {
            case 1 -> net.minecraft.server.permissions.PermissionLevel.GAMEMASTERS;
            case 2 -> net.minecraft.server.permissions.PermissionLevel.ADMINS;
            default -> net.minecraft.server.permissions.PermissionLevel.OWNERS;
        };
        return new net.minecraft.server.permissions.Permission.HasCommandLevel(level);
    }
    //?}

    /** Chat text that runs `command` when clicked and shows `hover` under the pointer. */
    public static net.minecraft.network.chat.MutableComponent clickable(
        net.minecraft.network.chat.MutableComponent text, String command, Component hover) {
        //? if >=26 {
        return text.withStyle(style -> style
            .withClickEvent(new net.minecraft.network.chat.ClickEvent.RunCommand(command))
            .withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(hover)));
        //?} else {
        /*return text.withStyle(style -> style
            .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, command))
            .withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, hover)));
        *///?}
    }

    /**
     * A command node's requirement of a Bedrock permission level.
     *
     * Bedrock's `Any` is Java's level 0, `GameDirectors` (1) is Java's gamemaster level 2, `Admin` (2)
     * is 3, and `Host` (3) and `Owner` (4) are both 4. A function runs at Java's level 2, so it may
     * run every `GameDirectors` command and none above.
     *
     * From 26.4 a node's requirement may only be a permission check, which the game can ask of the
     * source a line is parsed for before any command source exists.
     */
    public static java.util.function.Predicate<CommandSourceStack> requiring(int bedrockLevel) {
        //? if >=26.4 {
        /*return net.minecraft.commands.Commands.hasPermission(bedrockLevel <= 0
            ? net.minecraft.server.permissions.PermissionCheck.AlwaysPass.INSTANCE
            : new net.minecraft.server.permissions.PermissionCheck.Require(commandLevel(bedrockLevel)));
        *///?} else {
        return source -> allowedAt(source, bedrockLevel);
        //?}
    }

    /**
     * Sends a player on to another server, which is what Bedrock's `/transfer` does.
     *
     * Java gained the packet in 1.20.5 and 1.20.1 has no form of it, so there the player stays and
     * the caller says so.
     */
    public static boolean transfer(ServerPlayer player, String host, int port) {
        //? if >=1.21 {
        //? if >=26.4 {
        /*player.connection.send(
            new net.minecraft.network.protocol.common.ClientboundTransferPacket(host, port, java.util.Map.of()));
        *///?} else {
        player.connection.send(
            new net.minecraft.network.protocol.common.ClientboundTransferPacket(host, port));
        //?}
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /**
     * An entity's score under one objective, or zero while it has none.
     *
     * 1.21 gave a score holder an identity of its own, where before a score was filed under the name
     * the entity goes by on the scoreboard.
     */
    public static double score(Entity entity, String objective) {
        net.minecraft.world.scores.Scoreboard scoreboard = entity.level().getScoreboard();
        net.minecraft.world.scores.Objective named = scoreboard.getObjective(objective);
        if (named == null) return 0;

        //? if >=1.21 {
        net.minecraft.world.scores.ReadOnlyScoreInfo score = scoreboard.getPlayerScoreInfo(entity, named);
        return score == null ? 0 : score.value();
        //?} else {
        /*String holder = entity.getScoreboardName();
        return scoreboard.hasPlayerScore(holder, named)
            ? scoreboard.getOrCreatePlayerScore(holder, named).getScore() : 0;
        *///?}
    }

    /**
     * Whether mobs are allowed to change the world around them.
     *
     * A Bedrock behaviour that takes or places a block says whether it obeys this rule, so a goal
     * doing either has to ask. 26 moved the rules into their own package and typed them by value.
     */
    public static boolean mobGriefing(ServerLevel level) {
        //? if >=26 {
        return level.getGameRules().get(GameRules.MOB_GRIEFING);
        //?} else {
        /*return level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_MOBGRIEFING);
        *///?}
    }
}
