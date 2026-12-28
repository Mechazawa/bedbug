package at.ioexception.mcaddon.report;

import at.ioexception.mcaddon.bedrock.behaviour.BlockDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.ItemDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.ServerEntityDefinition;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.script.ScriptCoverage;
import at.ioexception.mcaddon.script.ScriptHost;
import at.ioexception.mcaddon.server.ServerSession;
import at.ioexception.mcaddon.util.LangText;
import com.google.gson.Gson;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * How well one add-on works here, for a player: a verdict, the problems that decided it, the
 * differences from Bedrock grouped by what a player notices, and the raw lines behind those.
 *
 * Gaps no one add-on can be held to are left out, since any add-on may have caused them. A script
 * runs where the world runs, so its facts are known only in that process; a server hands a client
 * the whole report for that reason.
 *
 * @param name     the add-on's name and version
 * @param problems what decided a verdict worse than "works", and what may make a "works" untrue
 * @param notices  the differences from Bedrock, a line per kind of note, worst group first
 * @param details  every raw gap and answer, as `/mcaddon` prints them
 */
public record Compatibility(String name, Verdict verdict, List<LangText> problems, List<Notice> notices,
    List<String> details, Contents contents) {

    /** The instruction that opens the report screen on a client. */
    public static final String KIND = "compatibility";

    private static final Gson GSON = new Gson();
    /** Under the length a network string carries, with room for the line saying what was left out. */
    private static final int SENT_LENGTH = 30000;

    /** One kind of note and how many different gaps it stands for. */
    public record Notice(NoteKind.Group group, LangText text, int count) {
        public String line() {
            return group.title().english() + ": " + text.english() + " (" + count + ")";
        }
    }

    /** What the add-on adds of its own, and whether it ships a script. */
    public record Contents(int entities, int items, int blocks, int sounds, boolean script) {
        private static final String KEY = "mcaddon.report.contents.";

        /** What a player gets, such as "Adds 3 mobs, 12 items and a script.", or null for nothing. */
        public LangText sentence() {
            List<LangText> parts = new ArrayList<>(Stream.of(part(entities, "mob"), part(items, "item"),
                    part(blocks, "block"), part(sounds, "sound"))
                .filter(Objects::nonNull)
                .toList());
            if (script) parts.add(LangText.of(KEY + "script"));
            if (parts.isEmpty()) return null;
            LangText last = parts.removeLast();
            LangText list = parts.isEmpty() ? last : LangText.of(KEY + "and", parts.stream()
                .reduce((first, next) -> LangText.of(KEY + "comma", first, next))
                .orElseThrow(), last);
            return LangText.of("mcaddon.report.contents", list);
        }

        private static LangText part(int count, String kind) {
            if (count == 0) return null;
            return LangText.of(KEY + kind + (count == 1 ? "" : "s"), count);
        }
    }

    /**
     * The report of an installed or visiting add-on, as this process sees it now. `world` is the set
     * the world open in this process plays, or null with no world open, where no add-on is off, and
     * `server` the server running the add-on's script here, or null where none does.
     */
    public static Compatibility of(ConvertedPack addon, AddonSet world, MinecraftServer server) {
        boolean active = world == null || world.converted().stream().anyMatch(one -> one.root().equals(addon.root()));
        ScriptHost host = server == null ? null : ServerSession.of(server).scripts();
        List<BedrockPack> scripted = addon.behaviours().stream()
            .filter(pack -> pack.manifest().scriptEntry() != null)
            .toList();
        List<ScriptCoverage.Notes> scripts = host == null ? List.of()
            : scripted.stream().map(host.coverage()::notes).toList();

        Map<String, NoteKind> named = new LinkedHashMap<>();
        addon.gaps().unsupportedNames().forEach(name -> named.put(name, NoteKind.of(name)));
        scripts.forEach(notes -> {
            notes.members().forEach(member -> named.put("script " + member, NoteKind.SCRIPT_MEMBER));
            notes.missingSounds().forEach(sound -> named.put("script sound " + sound, NoteKind.MISSING_SOUND));
            notes.commands().forEach(command -> named.put(command, NoteKind.of(command)));
        });
        Map<NoteKind, Long> kinds = named.values().stream()
            .filter(NoteKind::noticed)
            .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()));
        Set<NoteKind.Group> specific = kinds.keySet().stream()
            .filter(kind -> kind.plain() != null)
            .map(NoteKind::group)
            .collect(Collectors.toSet());
        List<Notice> notices = kinds.entrySet().stream()
            .sorted(Map.Entry.comparingByKey(Comparator.comparing(NoteKind::group)))
            .map(entry -> new Notice(entry.getKey().group(),
                entry.getKey().text(specific.contains(entry.getKey().group())), entry.getValue().intValue()))
            .toList();

        LangText startFailure = scripts.stream().map(ScriptCoverage.Notes::startFailure)
            .filter(Objects::nonNull).findFirst().orElse(null);
        int errors = scripts.stream().mapToInt(ScriptCoverage.Notes::errors).sum();
        String lastError = scripts.stream().map(ScriptCoverage.Notes::lastError)
            .filter(Objects::nonNull).reduce((first, last) -> last).orElse(null);
        PackManifest newest = addon.packs().stream().map(BedrockPack::manifest)
            .filter(PackManifest::newerThanKnown).findFirst().orElse(null);
        Contents contents = contentsOf(addon, !scripted.isEmpty());

        List<LangText> problems = new ArrayList<>();
        if (startFailure != null) problems.add(LangText.of("mcaddon.report.problem.script_start", startFailure));
        if (errors > 0) {
            problems.add(errors == 1 ? LangText.of("mcaddon.report.problem.error_once", lastError)
                : LangText.of("mcaddon.report.problem.errors", errors, lastError));
        }
        if (newest != null) {
            problems.add(LangText.of("mcaddon.report.problem.newer_engine", newest.minEngineVersion(),
                PackManifest.KNOWN_ENGINE));
        }

        List<String> details = new ArrayList<>(addon.gaps().lines());
        if (host != null) {
            scripted.stream().flatMap(pack -> host.coverage().report(pack).stream())
                .filter(line -> !line.equals(ScriptCoverage.ALL_IMPLEMENTED))
                .forEach(details::add);
        }

        int counted = notices.stream().mapToInt(Notice::count).sum();
        String failed = startFailure == null ? null : startFailure.english();
        Verdict verdict = new Verdict.Facts(active, counted, failed, errors,
            contents.entities() + contents.items() + contents.blocks() > 0, newest != null).verdict();
        return new Compatibility(addon.displayName() + " " + addon.pack().manifest().version(),
            verdict, problems, notices, details, contents);
    }

    private static Contents contentsOf(ConvertedPack addon, boolean script) {
        List<BedrockPack> behaviours = addon.behaviours();
        int entities = (int) behaviours.stream().flatMap(pack -> ServerEntityDefinition.readAll(pack).stream())
            .filter(definition -> !definition.identifier().startsWith("minecraft:"))
            .count();
        int items = behaviours.stream().mapToInt(pack -> ItemDefinition.readAll(pack).size()).sum();
        int blocks = behaviours.stream().mapToInt(pack -> BlockDefinition.readAll(pack).size()).sum();
        return new Contents(entities, items, blocks, addon.soundEvents().size(), script);
    }

    /** How many different things a player could notice work otherwise than in Bedrock. */
    public int differences() {
        return notices.stream().mapToInt(Notice::count).sum();
    }

    /** Everything, as lines of text: the verdict, the problems, the notices, then the details. */
    public List<String> lines() {
        return Stream.of(List.of(name + ": " + verdict.english()),
                problems.stream().map(LangText::english).toList(),
                notices.stream().map(Notice::line).toList(), details)
            .flatMap(List::stream)
            .toList();
    }

    /** The one line the log gives the add-on as the game starts. */
    public String logLine() {
        return "Loaded %s: %s, %s, %s, %s%s, %s; see the Add-Ons screen.".formatted(name,
            counted(contents.entities(), "entity", "entities"), counted(contents.items(), "item", "items"),
            counted(contents.blocks(), "block", "blocks"), counted(contents.sounds(), "sound", "sounds"),
            contents.script() ? ", a script" : "", counted(differences(), "difference", "differences"));
    }

    private static String counted(int count, String one, String many) {
        return count + " " + (count == 1 ? one : many);
    }

    /** As JSON short enough to send, the last details left out where the whole is too long. */
    public String encode() {
        String json = GSON.toJson(this);
        if (json.length() <= SENT_LENGTH) return json;

        List<String> kept = new ArrayList<>(details);
        while (!kept.isEmpty() && GSON.toJson(withDetails(kept)).length() > SENT_LENGTH) {
            kept.subList(Math.max(0, kept.size() - 10), kept.size()).clear();
        }
        kept.add("And " + (details.size() - kept.size()) + " more lines, which /mcaddon entities full prints.");
        return GSON.toJson(withDetails(kept));
    }

    private Compatibility withDetails(List<String> kept) {
        return new Compatibility(name, verdict, problems, notices, List.copyOf(kept), contents);
    }

    public static Compatibility decode(String json) {
        return GSON.fromJson(json, Compatibility.class);
    }
}
