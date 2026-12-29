package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.pack.GapReport;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
//? if >=26.4 {
/*import com.mojang.brigadier.Command;
import com.mojang.brigadier.RedirectModifier;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandBox;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.server.permissions.PermissionProviderCheck;
import java.util.function.Predicate;
*///?}
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.ExecuteCommand;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;

/**
 * The commands a Bedrock line is read against once it is translated.
 *
 * Java's own tree stays as Java builds it, with `/bedrock` beside its commands: that takes a whole
 * Bedrock line as text and reads it here. This tree holds the commands Bedrock has and Java does
 * not, the commands a pack's script declares, and every command of Java's own, so a translated line
 * may name any of them, while a Java data pack's line can name none of the first, and a script's
 * command only by its namespaced name. Its `execute`
 * is built against this tree, so the command behind a `run` is found here as well, and where both
 * editions have a command of one name, such as `particle`, this tree holds Bedrock's.
 */
public final class BedrockTree {
    //? if >=26.4 {
    /*/^*
     * One per command set, which the game builds again on every data pack reload.
     *
     * From 26.4 the game keeps no tree of its own once it has converted it, so the tree registration
     * builds is tied to the command set as the set's constructor returns, on the same thread.
     ^/
    private static final Map<Commands, BedrockTree> BY_COMMANDS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<BedrockTree> REGISTERED = new ThreadLocal<>();

    /^* The requirement a node built with no `requires` carries, which needs no permission. ^/
    private static final Predicate<?> UNRESTRICTED = Commands.literal("unrestricted").getRequirement();

    private CommandDispatcher<ParseContext> parsing;
    *///?} else {
    /** One per Java tree, which the game builds again on every data pack reload. */
    private static final Map<CommandDispatcher<CommandSourceStack>, BedrockTree> BY_JAVA_TREE =
        Collections.synchronizedMap(new WeakHashMap<>());
    //?}

    /**
     * Commands Bedrock and Java share a name and some forms of, where Bedrock adds forms of its own:
     * `place featurerule` and Bedrock's longer `place jigsaw` beside Java's `place`, `schedule
     * on_area_loaded` beside Java's `schedule function`, and the rules Java keeps none of beside
     * Java's own in `gamerule`. This tree's command of each name carries Java's forms as well.
     */
    private static final List<String> SHARED = List.of("place", "schedule", "gamerule");

    /**
     * Forms Java and this tree both have words of: Java's own shorter lines are merged into this
     * tree's node, which holds only the words Bedrock adds after them.
     */
    private static final Set<String> MERGED_FORMS = Set.of("structure");

    private final CommandDispatcher<CommandSourceStack> bedrock = new CommandDispatcher<>();
    private final CommandDispatcher<CommandSourceStack> java;
    private final Set<String> registered = new TreeSet<>();
    private boolean holdsJava;

    private BedrockTree(CommandDispatcher<CommandSourceStack> java) {
        this.java = java;
    }

    /** Builds the tree for this Java tree and puts `/bedrock` into the Java one. */
    public static BedrockTree register(CommandDispatcher<CommandSourceStack> java, CommandBuildContext context) {
        BedrockTree tree = new BedrockTree(java);
        BedrockCommands.register(tree.bedrock);
        SHARED.forEach(tree::alongsideJava);
        //? if >=26.4 {
        /*ExecuteCommand.register(tree.bedrock);
        REGISTERED.set(tree);
        *///?} else {
        ExecuteCommand.register(tree.bedrock, context);
        BY_JAVA_TREE.put(java, tree);
        //?}
        tree.bedrock.getRoot().getChildren().forEach(command -> tree.registered.add(command.getName()));

        // Anybody may type `/bedrock`: the command the line names decides who may run it, so the
        // commands Bedrock allows every player (`list`, `tell`, `packstack`) work for one.
        java.register(Commands.literal("bedrock")
            //? if >=26.4 {
            /*.then(Commands.argument("line", StringArgument.greedyString())
                .suggests(((ServerOnlyCustomSuggestion) (server, command, builder) ->
                    of(server).suggest(command.getSource(), builder)).toBrigadier())
            *///?} else {
            .then(Commands.argument("line", StringArgumentType.greedyString())
                .suggests((command, builder) -> of(command.getSource().getServer())
                    .suggest(command.getSource(), builder))
            //?}
                .executes(runningLine((command, source, topLevel) -> {
                    String written = StringArgumentType.getString(command, "line");
                    boolean typed = topLevel && command.getInput().startsWith("bedrock ");
                    if (WebSockets.connectTyped(source, written, typed)) return null;

                    PackCommand line = PackCommand.tryFrom(null, written);
                    return line == null ? null : line.read(source, GapReport.current());
                }))));
        return tree;
    }

    /**
     * Hangs the forms Java's command of this name has under this tree's command of the same name,
     * leaving out a form this tree builds a whole Bedrock version of, such as `place jigsaw`, and
     * merging one this tree only extends, which is `place structure`.
     */
    private void alongsideJava(String name) {
        CommandNode<CommandSourceStack> ours = bedrock.getRoot().getChild(name);
        CommandNode<CommandSourceStack> javas = java.getRoot().getChild(name);
        if (ours == null || javas == null) return;
        javas.getChildren().stream()
            .filter(form -> ours.getChild(form.getName()) == null || MERGED_FORMS.contains(form.getName()))
            .forEach(ours::addChild);
    }

    /**
     * An argument of a Bedrock command.
     *
     * Java's own builder refuses, from 26.4, any argument it cannot send a client, and Bedrock's
     * commands are never sent: a client only sees `/bedrock` and its one line of text.
     */
    public static <T> RequiredArgumentBuilder<CommandSourceStack, T> argument(String name, ArgumentType<T> type) {
        return RequiredArgumentBuilder.argument(name, type);
    }

    //? if >=26.4 {
    /*/^* Ties the tree registration just built to the command set it was built for. ^/
    public static void built(Commands commands) {
        BedrockTree tree = REGISTERED.get();
        REGISTERED.remove();
        if (tree != null) BY_COMMANDS.put(commands, tree);
    }
    *///?}

    /** The tree a translated line is read against on this server. */
    public static BedrockTree of(MinecraftServer server) {
        //? if >=26.4 {
        /*BedrockTree tree = BY_COMMANDS.get(server.getCommands());
        *///?} else {
        BedrockTree tree = BY_JAVA_TREE.get(server.getCommands().getDispatcher());
        //?}
        if (tree == null) throw new IllegalStateException("No Bedrock command tree was built beside Java's.");
        return tree;
    }

    /** The names of the commands registered into this tree, not those it holds of Java's. */
    public synchronized Set<String> registered() {
        return new TreeSet<>(registered);
    }

    /** A script's own command, which a Bedrock line names as well as Java's tree. */
    public synchronized void register(LiteralArgumentBuilder<CommandSourceStack> command) {
        bedrock.register(command);
        registered.add(command.getLiteral());
        //? if >=26.4 {
        /*parsing = null;
        *///?}
    }

    /**
     * The line read for this source.
     *
     * From 26.4 a line is read against a copy of the tree whose nodes ask what the line is parsed
     * for, and the context comes back holding that in place of the source, as Java's own does.
     */
    @SuppressWarnings("unchecked")
    public ParseResults<CommandSourceStack> parse(String line, CommandSourceStack source) {
        //? if >=26.4 {
        /*return (ParseResults<CommandSourceStack>) (ParseResults<?>) parsing().parse(line, ParseContext.of(source));
        *///?} else {
        return holding().parse(line, source);
        //?}
    }

    //? if >=26.4 {
    /*private synchronized CommandDispatcher<ParseContext> parsing() {
        if (parsing == null) parsing = new Converter().convert(holding());
        return parsing;
    }

    /^*
     * The game's own conversion with every node's suggestions kept, which suggest from fixed lists
     * and never ask the source, so a Bedrock word is still suggested.
     ^/
    private static final class Converter extends CommandBox.NodeConverter<CommandSourceStack, ParseContext> {
        @Override
        protected Predicate<ParseContext> convert(Predicate<CommandSourceStack> requirement) {
            if (requirement instanceof PermissionProviderCheck<?> check) return check.cast();
            if (requirement == UNRESTRICTED) return null;
            throw new UnsupportedOperationException("A Bedrock command node asks for more than a permission.");
        }

        @Override
        @SuppressWarnings("unchecked")
        protected Command<ParseContext> convert(Command<CommandSourceStack> command) {
            return (Command<ParseContext>) (Command<?>) command;
        }

        @Override
        @SuppressWarnings("unchecked")
        protected RedirectModifier<ParseContext> convert(RedirectModifier<CommandSourceStack> modifier) {
            return (RedirectModifier<ParseContext>) (RedirectModifier<?>) modifier;
        }

        @Override
        @SuppressWarnings("unchecked")
        protected SuggestionProvider<ParseContext> convert(SuggestionProvider<CommandSourceStack> suggestions) {
            return (SuggestionProvider<ParseContext>) (SuggestionProvider<?>) suggestions;
        }
    }
    *///?}

    /**
     * This tree with every command of Java's beside Bedrock's own.
     *
     * Java's are added the first time a line is read rather than as the trees are built, because
     * other mods register theirs into Java's tree after this mod has.
     */
    private synchronized CommandDispatcher<CommandSourceStack> holding() {
        if (holdsJava) return bedrock;
        holdsJava = true;

        List<CommandNode<CommandSourceStack>> held = new java.util.ArrayList<>();
        for (CommandNode<CommandSourceStack> command : java.getRoot().getChildren()) {
            if (command.getName().equals("bedrock") || bedrock.getRoot().getChild(command.getName()) != null) continue;
            held.add(aimedHere(command));
        }

        Set<CommandNode<CommandSourceStack>> reached = reachable(bedrock.getRoot(), held);
        held.stream().filter(command -> pointsWithin(command, reached, identitySet()))
            .forEach(bedrock.getRoot()::addChild);
        return bedrock;
    }

    /**
     * A Java alias of a command this tree holds a Bedrock version of, or of Java's whole tree, made to
     * lead here instead: `tp` reaches this tree's `teleport` where it has one.
     */
    private CommandNode<CommandSourceStack> aimedHere(CommandNode<CommandSourceStack> command) {
        CommandNode<CommandSourceStack> target = command.getRedirect();
        if (target == null) return command;

        CommandNode<CommandSourceStack> ours = target == java.getRoot() ? bedrock.getRoot()
            : java.getRoot().getChild(target.getName()) == target ? bedrock.getRoot().getChild(target.getName())
            : null;
        if (ours == null || ours == target) return command;
        return Commands.literal(command.getName()).requires(command.getRequirement())
            .forward(ours, command.getRedirectModifier(), command.isFork()).build();
    }

    private static Set<CommandNode<CommandSourceStack>> reachable(CommandNode<CommandSourceStack> root,
        List<CommandNode<CommandSourceStack>> held) {
        Set<CommandNode<CommandSourceStack>> reached = identitySet();
        java.util.ArrayDeque<CommandNode<CommandSourceStack>> open = new java.util.ArrayDeque<>(held);
        open.add(root);
        while (!open.isEmpty()) {
            CommandNode<CommandSourceStack> node = open.pop();
            if (reached.add(node)) open.addAll(node.getChildren());
        }
        return reached;
    }

    /** Nodes compare by what they hold, and one tree holds many alike. */
    private static Set<CommandNode<CommandSourceStack>> identitySet() {
        return Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    }

    /**
     * Whether every command the node leads on to is in the tree. A Java command leading back into a
     * Java command this tree replaced would read on into Java's tree, and from 26.4 the game refuses
     * to convert a tree with such a node in it, so such a command is left out.
     */
    private static boolean pointsWithin(CommandNode<CommandSourceStack> node,
        Set<CommandNode<CommandSourceStack>> reached, Set<CommandNode<CommandSourceStack>> seen) {
        if (!seen.add(node)) return true;
        if (node.getRedirect() != null && !reached.contains(node.getRedirect())) return false;
        return node.getChildren().stream().allMatch(child -> pointsWithin(child, reached, seen));
    }

    /**
     * What comes next in a Bedrock line, in the words this tree knows.
     *
     * From 26.4 the game asks with what the line is typed for, which reads a line as well.
     */
    //? if >=26.4 {
    /*private CompletableFuture<Suggestions> suggest(ParseContext typedFor, SuggestionsBuilder builder) {
        CommandDispatcher<ParseContext> tree = parsing();
        return tree.getCompletionSuggestions(tree.parse(builder.getRemaining(), typedFor))
    *///?} else {
    private CompletableFuture<Suggestions> suggest(CommandSourceStack source, SuggestionsBuilder builder) {
        CommandDispatcher<CommandSourceStack> tree = holding();
        return tree.getCompletionSuggestions(tree.parse(builder.getRemaining(), source))
    //?}
            .thenApply(found -> {
                SuggestionsBuilder shifted = builder.createOffset(builder.getStart() + found.getRange().getStart());
                found.getList().forEach(suggestion -> shifted.suggest(suggestion.getText(), suggestion.getTooltip()));
                return shifted.build();
            });
    }

    @FunctionalInterface
    private interface LineReader {
        /**
         * Null for a line with nothing in it to run.
         *
         * `topLevel` is whether the command is the one a chat line or a command block started, as
         * against a line of a function. From 1.20.3 a function's lines run one frame deeper; before
         * that nothing tells them apart and it is always false.
         */
        PackCommand.ReadLine read(com.mojang.brigadier.context.CommandContext<CommandSourceStack> command,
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
    private static com.mojang.brigadier.Command<CommandSourceStack> runningLine(LineReader reader) {
        //? if >=1.21 {
        return new RunningLine(reader);
        //?} else {
        /*return command -> {
            PackCommand.ReadLine read = reader.read(command, command.getSource(), false);
            if (read == null) return 0;
            try {
                return read.runToEnd();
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
            PackCommand.ReadLine read = reader.read(step.getTopContext().copyFor(sender), sender,
                output.currentFrame().depth() == 0);
            if (read == null) return;

            com.mojang.brigadier.context.ContextChain<CommandSourceStack> chain;
            try {
                chain = read.chain();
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
}
