package at.ioexception.mcaddon.platform;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;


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
    /**
     * Runs a chain of parsed contexts to its end before returning, functions it calls included, and
     * answers what it returned.
     *
     * From 1.20.3 a command runs inside an execution context, and the dispatcher alone refuses a
     * `function`. The server's own context runs a line queued while another command is running only
     * once that command is done, so the line gets a context of its own. A failure there reaches the
     * source as a message rather than being thrown, so the source has to be one that hears it.
     */
    public static int runToEnd(com.mojang.brigadier.context.ContextChain<CommandSourceStack> chain, String line,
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
}
