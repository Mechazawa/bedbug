package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.convert.Functions;
import at.ioexception.mcaddon.platform.PlatformCommands;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import net.minecraft.commands.CommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One Bedrock line, translated and read against the {@link BedrockTree}.
 *
 * Every Bedrock line reaches the game through here: the ones an operator or a function types after
 * `/bedrock`, and the ones a script, an entity event, an animation, a dialogue scene and a block run.
 * Each is translated by the same code and as the add-on that wrote it, so a bare function name
 * reaches the function that add-on ships; a line with no add-on behind it looks for the function in
 * every add-on alike. The same few lines are run every tick, so a translation is kept per add-on and
 * line.
 *
 * Brigadier raises the same kind of failure for a line it cannot read and one that read fine and
 * then declined, and only the first says this mod is missing something, so running a line reports
 * the two apart.
 */
public final class PackCommand {
    /** Lines kept translated, beyond which the least recently run is translated again when next run. */
    private static final int KEPT = 2048;

    private static final DynamicCommandExceptionType UNTRANSLATABLE = new DynamicCommandExceptionType(
        what -> Component.literal(refusal(what.toString())));

    /**
     * What a player reads for a line that cannot run, from the reason the translation gave.
     *
     * The reasons are written for the report of what a pack asked for, such as `command foo`.
     * A server's text is a literal, because a client without this mod would show a translation key.
     */
    static String refusal(String reasons) {
        if (reasons.matches("command \\S+")) {
            String name = reasons.substring("command ".length());
            return Functions.hasNoJavaForm(name)
                ? "The Bedrock command " + name + " has no Java Edition counterpart."
                : "Bedrock has no command named " + name + ".";
        }
        return "Java Edition cannot run this line: " + reasons + ".";
    }

    private static final Map<String, PackCommand> TRANSLATED = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, PackCommand> eldest) {
            return size() > KEPT;
        }
    };

    private final String java;
    private final List<String> untranslatable;

    private PackCommand(String java, List<String> untranslatable) {
        this.java = java;
        this.untranslatable = untranslatable;
    }

    /**
     * A Bedrock line as the add-on writing under this namespace wrote it, or null for a blank line
     * or a comment, which run nothing. A null namespace stands for an add-on not told apart from
     * the others, whose function calls are looked for in every add-on alike.
     */
    public static PackCommand tryFrom(String namespace, String line) {
        String stripped = line == null ? "" : line.strip();
        if (stripped.isEmpty() || stripped.startsWith("#")) return null;

        synchronized (TRANSLATED) {
            return TRANSLATED.computeIfAbsent(namespace + " " + stripped, key -> {
                Set<String> unsupported = new LinkedHashSet<>();
                String java = Functions.line(stripped, ActiveAddons.active().functions().issuedBy(namespace),
                    unsupported);
                return new PackCommand(java, List.copyOf(unsupported));
            });
        }
    }

    /** A line this mod built in the words the tree reads, which only needs running and reporting. */
    public static PackCommand java(String line) {
        return new PackCommand(line.startsWith("/") ? line.substring(1) : line, List.of());
    }

    /**
     * What the command returned, and zero for one that could not be run at all.
     *
     * It runs to its end before this returns, with the authority Java gives a function, and says
     * nothing to whoever runs it.
     */
    public int run(CommandSourceStack source, CommandReport report) {
        Heard heard = new Heard(false);
        ReadLine read;
        try {
            read = read(PlatformCommands.withFunctionPermission(source).withSource(heard), report);
        } catch (CommandSyntaxException reported) {
            return 0;
        }

        try {
            int returned = read.runToEnd();
            if (heard.failure != null) report.declined(java, heard.failure);
            return returned;
        } catch (CommandSyntaxException declined) {
            report.declined(java, declined.getMessage());
            return 0;
        } finally {
            read.finish();
        }
    }

    /**
     * What the line said back, run to its end as this source with the source's own authority.
     *
     * Nothing it says reaches the source, and nothing about it is reported, because the line is no
     * add-on's.
     */
    public Said said(CommandSourceStack source) {
        Heard heard = new Heard(true);
        ReadLine read;
        try {
            read = read(source.withSource(heard), CommandReport.NONE);
        } catch (CommandSyntaxException unreadable) {
            return new Said(false, true, unreadable.getMessage());
        }

        try {
            read.runToEnd();
            return heard.failure != null ? new Said(true, true, heard.failure)
                : new Said(true, false, heard.success == null ? "" : heard.success);
        } catch (CommandSyntaxException declined) {
            return new Said(true, true, declined.getMessage());
        } finally {
            read.finish();
        }
    }

    /** Whether a line was read, whether it failed, and its failure or else the last thing it said. */
    public record Said(boolean read, boolean failed, String message) {
    }

    /**
     * The line read for this source against the tree, its `hasitem`, `haspermission` and
     * `has_property` arguments already answered.
     *
     * What could not be translated or read is reported and thrown, so a source that typed the line
     * is told why nothing ran.
     */
    public ReadLine read(CommandSourceStack source, CommandReport report)
        throws CommandSyntaxException {
        untranslatable.forEach(report::untranslatable);
        if (java == null) throw UNTRANSLATABLE.create(String.join(", ", untranslatable));

        SelectorTags tags;
        try {
            tags = SelectorTags.tryFrom(java);
        } catch (CommandSyntaxException unreadable) {
            report.unreadable(java, unreadable.getMessage());
            throw unreadable;
        }

        String line = tags == null ? java : tags.line();
        ParseResults<CommandSourceStack> parsed = BedrockTree.of(source.getServer()).parse(line, source);
        if (!parsed.getExceptions().isEmpty() || parsed.getReader().canRead()) {
            CommandSyntaxException unreadable = unreadable(parsed);
            report.unreadable(java, unreadable.getMessage());
            throw unreadable;
        }

        if (tags != null) tags.tag(source.getServer());
        return new ReadLine(parsed, source, line, tags);
    }

    /**
     * A line read against the Bedrock tree, with the source it runs as kept beside it: from 26.4 the
     * parsed context holds what the line was parsed for rather than the source.
     */
    public record ReadLine(ParseResults<CommandSourceStack> parsed, CommandSourceStack source, String line,
        SelectorTags tags) {
        //? if >=1.21 {
        /** The line as one chain of contexts, the shape an execution queues. */
        com.mojang.brigadier.context.ContextChain<CommandSourceStack> chain() throws CommandSyntaxException {
            return com.mojang.brigadier.context.ContextChain.tryFlatten(parsed.getContext().build(line))
                .orElseThrow(() -> CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownCommand()
                    .createWithContext(parsed.getReader()));
        }
        //?}

        /** Runs the line to its end before returning, functions it calls included, and answers what it returned. */
        public int runToEnd() throws CommandSyntaxException {
            //? if >=1.21 {
            return PlatformCommands.runToEnd(chain(), line, source);
            //?} else {
            /*return source.getServer().getCommands().getDispatcher().execute(parsed);
            *///?}
        }

        /** Asked once the line, and everything it started, has run. */
        public void finish() {
            if (tags != null) tags.finish();
        }
    }

    /**
     * Keeps the first failure a command reports and, when asked to, the last success.
     *
     * Both reach a source through one method, and only a failure arrives coloured red, which is how
     * `CommandSourceStack.sendFailure` marks it.
     */
    private static final class Heard implements CommandSource {
        private static final TextColor FAILURE = TextColor.fromLegacyFormat(ChatFormatting.RED);

        private final boolean keepsSuccess;
        private String failure;
        private String success;

        private Heard(boolean keepsSuccess) {
            this.keepsSuccess = keepsSuccess;
        }

        @Override
        public void sendSystemMessage(Component message) {
            if (keepsSuccess && !FAILURE.equals(message.getStyle().getColor())) {
                success = message.getString();
            } else if (failure == null) {
                failure = message.getString();
            }
        }

        @Override
        public boolean acceptsSuccess() {
            return keepsSuccess;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }

    /** What Brigadier objected to, or where it stopped reading when it said nothing. */
    private static CommandSyntaxException unreadable(ParseResults<CommandSourceStack> parsed) {
        return parsed.getExceptions().values().stream().findFirst()
            .orElseGet(() -> CommandSyntaxException.BUILT_IN_EXCEPTIONS.dispatcherUnknownCommand()
                .createWithContext(parsed.getReader()));
    }
}
