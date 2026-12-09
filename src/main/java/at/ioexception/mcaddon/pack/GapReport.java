package at.ioexception.mcaddon.pack;

import at.ioexception.mcaddon.server.CommandReport;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * What one pack asked for that this mod does not do, and the answers the game gave it.
 *
 * Each pack owns one. A reader that does not hold the pack writes into {@link #current()}, which is
 * the pack whose files or entity this thread is working on, and {@link #SHARED} where no pack is.
 */
public final class GapReport implements CommandReport {
    /** Gaps that no one add-on can be held to, such as a line an operator typed after `/bedrock`. */
    public static final GapReport SHARED = new GapReport();

    private static final ThreadLocal<GapReport> IN_SCOPE = new ThreadLocal<>();

    private final Map<String, Integer> unsupported = new TreeMap<>();
    private final Map<String, String> declined = new TreeMap<>();
    private final Map<String, Integer> undeclared = new TreeMap<>();
    private final Map<String, Integer> unknownBones = new TreeMap<>();
    private final Set<String> unloaded = new TreeSet<>();
    private final Set<String> mojangCopies = new TreeSet<>();
    private final Map<String, Integer> malformed = new TreeMap<>();

    /** The report of the pack this thread is working for, or {@link #SHARED}. */
    public static GapReport current() {
        GapReport scoped = IN_SCOPE.get();
        return scoped == null ? SHARED : scoped;
    }

    /** Runs `work` with this report as {@link #current()}, and puts the one before it back after. */
    public <T> T during(Supplier<T> work) {
        GapReport before = IN_SCOPE.get();
        IN_SCOPE.set(this);
        try {
            return work.get();
        } finally {
            IN_SCOPE.set(before);
        }
    }

    public void during(Runnable work) {
        during(() -> {
            work.run();
            return null;
        });
    }

    /** Counted rather than logged one by one: a pack uses the same component on every entity it has. */
    public synchronized void unsupported(String component) {
        unsupported.merge(component, 1, Integer::sum);
    }

    /**
     * Names each of these fields the object carries, under a subsystem prefix.
     *
     * The drawing readers hold their dropped field names in a constant beside the reader rather than
     * inside it, because `tools/census/model.py` reads a reader's own string literals to decide what
     * it acts on and a field reported here is still dropped.
     */
    public void unsupportedFields(String prefix, JsonObject body, List<String> fields) {
        if (body == null) return;

        fields.stream().filter(body::has).forEach(field -> unsupported(prefix + " " + field));
    }

    /**
     * A name a pack uses that none of its files declares, such as an event its entity does not
     * carry or an effect its client entity does not map.
     *
     * Bedrock does nothing with such a name past a content log error, so it is listed with the
     * answers rather than among the gaps.
     */
    public synchronized void undeclared(String name) {
        undeclared.merge(name, 1, Integer::sum);
    }

    /**
     * A bone a clip played on one of the game's own mobs names that no part of Java's model of the
     * mob answers to, as `bone on mob`.
     *
     * Bedrock's geometry for its own mobs is not shipped with this mod, so whether Bedrock's model
     * carries the bone is not known here, and the line claims neither a gap nor a loose end.
     */
    public synchronized void unknownBone(String bone, String mob) {
        unknownBones.merge(bone + " on " + mob, 1, Integer::sum);
    }

    /** A file a pack ships that Bedrock reads and then leaves out without a word, named with the reason. */
    public synchronized void unloaded(String file) {
        unloaded.add(file);
    }

    /** A value a pack wrote where a number belongs that reads as none, as JSON. */
    public synchronized void malformed(String value) {
        malformed.merge(value, 1, Integer::sum);
    }

    /** An entry a pack copied unchanged out of one of Mojang's own files, which the game answers itself. */
    public synchronized void mojangCopy(String entry) {
        mojangCopies.add(entry);
    }

    @Override
    public void untranslatable(String what) {
        unsupported(what);
    }

    @Override
    public void unreadable(String command, String reason) {
        unsupported("command " + command.split(" ")[0] + " that did not parse: " + reason);
    }

    /**
     * A command a pack's data ran that the game read and then declined, by its first word.
     *
     * This is the game answering, such as a selector that matched nothing, so it is listed apart
     * from the gaps rather than among them.
     */
    @Override
    public synchronized void declined(String command, String reason) {
        declined.putIfAbsent(command.split(" ")[0], reason);
    }

    /** One report holding everything these hold, each count added up. */
    public static GapReport sum(Collection<GapReport> reports) {
        GapReport sum = new GapReport();
        reports.forEach(report -> {
            synchronized (report) {
                report.unsupported.forEach((name, uses) -> sum.unsupported.merge(name, uses, Integer::sum));
                report.declined.forEach(sum.declined::putIfAbsent);
                report.undeclared.forEach((name, uses) -> sum.undeclared.merge(name, uses, Integer::sum));
                report.unknownBones.forEach((name, uses) -> sum.unknownBones.merge(name, uses, Integer::sum));
                sum.unloaded.addAll(report.unloaded);
                sum.mojangCopies.addAll(report.mojangCopies);
                report.malformed.forEach((value, uses) -> sum.malformed.merge(value, uses, Integer::sum));
            }
        });
        return sum;
    }

    public synchronized boolean isEmpty() {
        return unsupported.isEmpty() && declined.isEmpty() && undeclared.isEmpty() && unknownBones.isEmpty()
            && unloaded.isEmpty() && mojangCopies.isEmpty() && malformed.isEmpty();
    }

    /** What the pack asked of its data that this mod does not implement, with a heading, or nothing. */
    public synchronized List<String> gaps() {
        List<String> lines = new ArrayList<>();
        section(lines, "What the packs asked for that this mod does not implement:",
            counted(unsupported));
        return lines;
    }

    /** Each name {@link #gaps} lists, without its count. */
    public synchronized List<String> unsupportedNames() {
        return List.copyOf(unsupported.keySet());
    }

    /** The gaps, then the answers. */
    public List<String> lines() {
        List<String> lines = new ArrayList<>(gaps());
        lines.addAll(answers());
        return lines;
    }

    public synchronized List<String> answers() {
        List<String> lines = new ArrayList<>();
        section(lines, "Commands the packs' entities and blocks ran that the game declined:",
            declined.entrySet().stream().map(entry -> entry.getKey() + ": " + entry.getValue()).toList());
        section(lines, "Names the packs use that none of their files declare, which Bedrock ignores too:",
            counted(undeclared));
        section(lines, "Bones clips played on the game's own mobs name that Java's model of the mob has no part"
            + " for. Bedrock's geometry of those mobs is not shipped here to check them against:",
            counted(unknownBones));
        section(lines, "Files the packs ship that Bedrock does not load either:", List.copyOf(unloaded));
        section(lines, "Entries the packs copy unchanged from Mojang's own files. Each matches Mojang's own,"
            + " so it is left to Java:", List.copyOf(mojangCopies));
        section(lines, "Values the packs wrote where a number belongs that are not one, which Bedrock reads as"
            + " the field's default too:", counted(malformed));
        return lines;
    }

    private static List<String> counted(Map<String, Integer> names) {
        return names.entrySet().stream().map(entry -> entry.getKey() + " x" + entry.getValue()).toList();
    }

    private static void section(List<String> lines, String heading, List<String> entries) {
        if (entries.isEmpty()) return;
        lines.add(heading);
        entries.forEach(entry -> lines.add("    " + entry));
    }
}
