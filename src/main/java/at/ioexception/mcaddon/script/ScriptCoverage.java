package at.ioexception.mcaddon.script;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.server.CommandReport;
import at.ioexception.mcaddon.util.LangText;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.PolyglotException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the packs' scripts asked for that this mod does not do, kept per pack.
 *
 * A loader that silently does nothing for half a pack is worse than one that says which half, so
 * every unimplemented script member, every sound a pack names that does not exist and every command
 * that would not parse is counted here and reported rather than thrown.
 *
 * Every pack's script shares one copy of each module, so the pack asking is read off the script
 * stack: the innermost frame whose file sits under a pack's header uuid, the folder `ScriptHost`
 * loads the pack's scripts into. A gap no such frame leads to is kept apart, under no pack.
 */
public final class ScriptCoverage implements CommandReport {
    private static final Pattern PACK_FOLDER = Pattern.compile(
        "/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})/", Pattern.CASE_INSENSITIVE);

    /** What a report says of scripts that asked for nothing missing. */
    public static final String ALL_IMPLEMENTED = "Everything the packs asked for was implemented.";

    private final List<BedrockPack> packs;
    private final Map<BedrockPack, Tally> byPack = new LinkedHashMap<>();
    private final Tally shared = new Tally();

    /** @param packs the packs whose scripts run */
    public ScriptCoverage(List<BedrockPack> packs) {
        this.packs = List.copyOf(packs);
    }

    public synchronized void unsupported(String member) {
        caller().unsupported.merge(member, 1, Integer::sum);
    }

    public synchronized void missingSound(String sound) {
        caller().missingSounds.merge(sound, 1, Integer::sum);
    }

    /** The pack's script did not start, for this reason. Nothing of it runs. */
    public synchronized void didNotStart(BedrockPack pack, LangText reason) {
        byPack.computeIfAbsent(pack, any -> new Tally()).startFailure = reason;
    }

    /**
     * A script error that stopped one call into the scripts. `where` is the error's stack, whose
     * innermost frame under a pack's folder names the pack, or the running script's stack when it
     * names none.
     */
    public synchronized void failed(String message, String where) {
        BedrockPack named = packs.size() == 1 ? packs.get(0) : packIn(where);
        Tally tally = named != null ? byPack.computeIfAbsent(named, any -> new Tally()) : caller();
        tally.errors++;
        tally.lastError = message;
    }

    @Override
    public synchronized void untranslatable(String what) {
        caller().untranslatable.merge(what, 1, Integer::sum);
    }

    @Override
    public synchronized void unreadable(String command, String reason) {
        caller().failedCommands.putIfAbsent(command.split(" ")[0], reason);
    }

    @Override
    public synchronized void declined(String command, String reason) {
        caller().refusedCommands.putIfAbsent(command.split(" ")[0], reason);
    }

    /** Every pack's script together, then each pack's own, then what no pack can be held to. */
    public synchronized List<String> report() {
        Tally total = new Tally();
        byPack.values().forEach(total::add);
        total.add(shared);
        List<String> lines = new ArrayList<>(total.lines());
        byPack.forEach((pack, tally) -> {
            lines.add(pack.displayName() + ":");
            tally.lines().forEach(line -> lines.add("    " + line));
        });
        if (!shared.isEmpty()) {
            lines.add("Not tied to one pack's script:");
            shared.lines().forEach(line -> lines.add("    " + line));
        }
        return lines;
    }

    /** What this pack's script asked for and did not get, or nothing. */
    public synchronized List<String> report(BedrockPack pack) {
        Tally tally = byPack.get(pack);
        return tally == null ? List.of() : tally.lines();
    }

    /** What this pack's script asked for and did not get, and whether it started and ran cleanly. */
    public synchronized Notes notes(BedrockPack pack) {
        Tally tally = byPack.getOrDefault(pack, new Tally());
        return new Notes(List.copyOf(tally.unsupported.keySet()), List.copyOf(tally.missingSounds.keySet()),
            java.util.stream.Stream.concat(tally.untranslatable.keySet().stream(),
                tally.failedCommands.keySet().stream().map(command -> "command " + command + " that did not parse"))
                .toList(),
            tally.startFailure, tally.errors, tally.lastError);
    }

    /**
     * One pack's script, as the compatibility report reads it.
     *
     * @param members       script members it used that this mod does not implement
     * @param missingSounds sounds it played that are not registered
     * @param commands      command parts it ran that could not be translated or did not parse
     * @param startFailure  why it did not start, or null when it started
     */
    public record Notes(List<String> members, List<String> missingSounds, List<String> commands,
        LangText startFailure, int errors, String lastError) {
    }

    /** What no pack's script can be held to, which may have come from any of them. */
    public synchronized List<String> unattributed() {
        return shared.isEmpty() ? List.of() : shared.lines();
    }

    void logReport() {
        report().forEach(McAddon.LOGGER::debug);
    }

    private Tally caller() {
        BedrockPack pack = packs.size() == 1 ? packs.get(0) : calling();
        return pack == null ? shared : byPack.computeIfAbsent(pack, any -> new Tally());
    }

    /** The pack the innermost script frame belongs to, or null outside a script or past every pack's frame. */
    private BedrockPack calling() {
        try {
            return packIn(Context.getCurrent().eval("js", "new Error().stack").asString());
        } catch (IllegalStateException | PolyglotException outside) {
            return null;
        }
    }

    /** The pack whose folder the first path of this stack lies under, or null. */
    private BedrockPack packIn(String stack) {
        if (stack == null) return null;
        Matcher found = PACK_FOLDER.matcher(stack);
        if (!found.find()) return null;

        String uuid = found.group(1);
        return packs.stream()
            .filter(pack -> pack.manifest().uuid().toString().equalsIgnoreCase(uuid))
            .findFirst()
            .orElse(null);
    }

    /** The gaps of one pack's script, or of none. */
    private static final class Tally {
        private final Map<String, Integer> unsupported = new LinkedHashMap<>();
        private final Map<String, Integer> untranslatable = new LinkedHashMap<>();
        private final Map<String, Integer> missingSounds = new LinkedHashMap<>();
        private final Map<String, String> failedCommands = new LinkedHashMap<>();
        private final Map<String, String> refusedCommands = new LinkedHashMap<>();
        private LangText startFailure;
        private int errors;
        private String lastError;

        boolean isEmpty() {
            return startFailure == null && errors == 0 && unsupported.isEmpty() && untranslatable.isEmpty()
                && missingSounds.isEmpty()
                && failedCommands.isEmpty() && refusedCommands.isEmpty();
        }

        void add(Tally other) {
            other.unsupported.forEach((name, uses) -> unsupported.merge(name, uses, Integer::sum));
            other.untranslatable.forEach((name, uses) -> untranslatable.merge(name, uses, Integer::sum));
            other.missingSounds.forEach((name, uses) -> missingSounds.merge(name, uses, Integer::sum));
            other.failedCommands.forEach(failedCommands::putIfAbsent);
            other.refusedCommands.forEach(refusedCommands::putIfAbsent);
            errors += other.errors;
            if (other.lastError != null) lastError = other.lastError;
            if (other.startFailure != null) startFailure = other.startFailure;
        }

        List<String> lines() {
            List<String> lines = new ArrayList<>();
            if (!unsupported.isEmpty()) {
                lines.add("Script members the packs used and this mod does not implement:");
                unsupported.forEach((member, calls) -> lines.add("    " + member + " x" + calls));
            }
            if (!missingSounds.isEmpty()) {
                lines.add("Sounds the packs played that are not registered:");
                missingSounds.forEach((sound, plays) -> lines.add("    " + sound + " x" + plays));
            }
            if (!untranslatable.isEmpty()) {
                lines.add("What the packs' commands asked for that this mod cannot translate:");
                untranslatable.forEach((what, runs) -> lines.add("    " + what + " x" + runs));
            }
            if (!failedCommands.isEmpty()) {
                lines.add("Commands the packs ran that did not parse:");
                failedCommands.forEach((command, reason) -> lines.add("    " + command + ": " + reason));
            }
            if (lines.isEmpty()) lines.add(ALL_IMPLEMENTED);
            if (errors > 0) {
                lines.add(0, "The script stopped " + (errors == 1 ? "once" : errors + " times")
                    + " with an error. The last: " + lastError);
            }
            if (startFailure != null) lines.add(0, "The script did not start: " + startFailure.english());

            // Listed after the verdict rather than among the gaps: a command the game read and then
            // declined is the game answering, and counting it would make a pack that asks about an
            // empty chunk read as a pack this mod cannot serve.
            if (!refusedCommands.isEmpty()) {
                lines.add("Commands the packs ran that the game declined:");
                refusedCommands.forEach((command, reason) -> lines.add("    " + command + ": " + reason));
            }
            return lines;
        }
    }
}
