package at.ioexception.mcaddon.resource;

import at.ioexception.mcaddon.pack.Archives;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.HeldAddons;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.pack.PackDiscovery;
import at.ioexception.mcaddon.pack.PackRole;
import at.ioexception.mcaddon.pack.PackSet;
import at.ioexception.mcaddon.pack.SemVer;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.registry.AddonRegistry;
import at.ioexception.mcaddon.script.ScriptHost;
import at.ioexception.mcaddon.util.LangText;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A file or folder a player dropped onto the game, read as the add-on it holds, and what installing
 * it does.
 *
 * @param name what the entry is called in `addons/` once installed, which its packs are reported under
 * @param message what the verdict means for this add-on, for the player
 * @param replaces the entries of `addons/` an update takes the place of, none for any other verdict
 * @param warnings what the add-on asks for that this game cannot give it, which does not stop it installing
 */
public record DroppedAddon(Path source, String name, List<BedrockPack> packs, Verdict verdict, Component message,
    List<String> replaces, List<Component> warnings) {

    public enum Verdict {
        /** Installed, and registered at once or as the open world closes. */
        NEW(0xFF55FF55),
        /** Copied into `addons/` and loaded at the next start, as it redefines something registered. */
        AFTER_RESTART(0xFFFFFF55),
        /** A copy of an installed add-on that is not older, put in its place at the next start. */
        UPDATE(0xFFFFFF55),
        REFUSED(0xFFFF5555);

        private final int colour;

        Verdict(int colour) {
            this.colour = colour;
        }

        /** The colour a screen writes the verdict in, as ARGB: green, yellow for a wait, red for a refusal. */
        public int colour() {
            return colour;
        }
    }

    /** A dropped file with the packs read out of it, before any verdict. */
    private record Found(Path source, String name, List<BedrockPack> packs, List<LangText> problems) {
        Map<UUID, SemVer> versions() {
            Map<UUID, SemVer> versions = new LinkedHashMap<>();
            packs.forEach(pack -> versions.putIfAbsent(pack.manifest().uuid(), pack.manifest().version()));
            return versions;
        }
    }

    /**
     * Every dropped file read, in the order dropped. Each is compared with what `addons/` holds and
     * what waits to go there. Of two copies of one add-on in the drop the newer is read, the first of
     * two of one version, and the other is refused.
     */
    public static List<DroppedAddon> read(List<Path> dropped) {
        HeldAddons held;
        try {
            held = HeldAddons.read(McAddonPaths.addons(), McAddonPaths.cache());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        Set<String> names = new HashSet<>();
        List<Found> found = new ArrayList<>();
        for (Path source : dropped) {
            String name = McAddonPaths.free(McAddonPaths.addons(), source.getFileName().toString(), names)
                .getFileName().toString();
            names.add(name);
            List<LangText> problems = new ArrayList<>();
            found.add(new Found(source, name, PackDiscovery.read(source, name, problems), problems));
        }

        // Two rules depend on each other: of two copies of one add-on the newer is read, and an add-on
        // updating part of an entry needs the rest of the entry among the add-ons that install. So the
        // verdicts are worked out again while an add-on is refused for a reason of its own, which takes
        // it out of both questions.
        Map<Found, DroppedAddon> settled = new HashMap<>();
        Map<Found, DroppedAddon> read;
        boolean changed;
        do {
            List<Found> candidates = found.stream().filter(one -> !settled.containsKey(one)).toList();
            Set<Found> twice = twice(candidates, Found::versions);
            Set<UUID> given = candidates.stream().filter(one -> !twice.contains(one))
                .flatMap(one -> one.versions().keySet().stream())
                .collect(Collectors.toSet());
            read = new LinkedHashMap<>();
            changed = false;
            for (Found one : found) {
                DroppedAddon verdict = settled.containsKey(one) ? settled.get(one) : twice.contains(one)
                    ? refusing(one, leftOut(one, candidates, twice)) : judged(one, held, given);
                if (!settled.containsKey(one) && !twice.contains(one) && verdict.verdict() == Verdict.REFUSED) {
                    settled.put(one, verdict);
                    changed = true;
                }
                read.put(one, verdict);
            }
        } while (changed);

        Set<UUID> available = held.packs();
        ActiveAddons.installed().packs().packs().forEach(pack -> available.add(pack.manifest().uuid()));
        return warned(List.copyOf(read.values()), available);
    }

    /**
     * Each of `read` with a warning for what it needs that neither `available` nor an add-on of `read`
     * that installs offers. A refused add-on installs nothing, so its packs are offered only where
     * they are available already.
     */
    static List<DroppedAddon> warned(List<DroppedAddon> read, Set<UUID> available) {
        Set<UUID> offered = new HashSet<>(available);
        read.stream().filter(addon -> addon.verdict() != Verdict.REFUSED)
            .flatMap(addon -> addon.packs().stream())
            .forEach(pack -> offered.add(pack.manifest().uuid()));
        return read.stream().map(addon -> addon.warnedAbout(offered)).toList();
    }

    /**
     * The add-ons a newer copy among `candidates` leaves out. Each add-on is weighed whole against the
     * copies kept before it that share a pack with it: it takes their place when it holds a higher
     * version of a shared pack and a lower one of none, and is left out otherwise, so of copies of one
     * version the first stays.
     */
    static <T> Set<T> twice(List<T> candidates, Function<T, Map<UUID, SemVer>> versions) {
        List<T> kept = new ArrayList<>();
        Set<T> left = new HashSet<>();
        for (T one : candidates) {
            List<T> sharing = kept.stream()
                .filter(other -> versions.apply(other).keySet().stream().anyMatch(versions.apply(one)::containsKey))
                .toList();
            if (sharing.stream().allMatch(other -> newer(versions.apply(one), versions.apply(other)))) {
                kept.removeAll(sharing);
                left.addAll(sharing);
                kept.add(one);
            } else {
                left.add(one);
            }
        }
        return left;
    }

    /**
     * Why a copy the drop leaves out is not installed: the version of the newer copy that is, or that
     * it was dropped twice.
     */
    private static Component leftOut(Found one, List<Found> candidates, Set<Found> twice) {
        return candidates.stream()
            .filter(other -> !twice.contains(other) && newer(other.versions(), one.versions()))
            .findFirst()
            .flatMap(other -> other.versions().entrySet().stream()
                .filter(pack -> one.versions().containsKey(pack.getKey()))
                .map(pack -> pack.getValue().toString())
                .findFirst())
            .<Component>map(version -> Component.translatable("mcaddon.drop.refused.newer_dropped", version))
            .orElseGet(() -> Component.translatable("mcaddon.drop.refused.twice"));
    }

    /** Whether `one` holds a higher version than `other` of a pack both hold, and a lower one of none. */
    private static boolean newer(Map<UUID, SemVer> one, Map<UUID, SemVer> other) {
        List<Integer> compared = one.entrySet().stream()
            .filter(pack -> other.containsKey(pack.getKey()))
            .map(pack -> pack.getValue().compareTo(other.get(pack.getKey())))
            .toList();
        return compared.stream().anyMatch(order -> order > 0) && compared.stream().noneMatch(order -> order < 0);
    }

    private static DroppedAddon judged(Found one, HeldAddons held, Set<UUID> alongside) {
        Path source = one.source();
        String name = one.name();
        List<BedrockPack> packs = one.packs();
        if (packs.isEmpty()) {
            return one.problems().isEmpty() ? refused(source, "mcaddon.drop.refused.kind")
                : refused(source, "mcaddon.drop.refused.because",
                    one.problems().get(0).replacing(name, source.getFileName().toString()).component());
        }
        HeldAddons.Match match;
        try {
            match = held.match(source, one.versions(), alongside);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return switch (match.kind()) {
            case NEW -> fresh(source, name, packs);
            case UPDATE -> new DroppedAddon(source, name, packs, Verdict.UPDATE, Component.translatable(
                "mcaddon.drop.update", match.from().toString(), match.to().toString()), match.replaces(), List.of());
            case INSTALLED -> refusing(one, Component.translatable("mcaddon.drop.refused.installed"));
            case OLDER -> refusing(one, Component.translatable("mcaddon.drop.refused.older", match.from().toString()));
            case WAITING -> refusing(one, Component.translatable("mcaddon.drop.refused.waiting",
                match.from().toString()));
            case PARTIAL -> refusing(one, Component.translatable("mcaddon.drop.refused.partial",
                String.join(", ", match.replaces())));
        };
    }

    /** A new add-on, which installs at once unless it redefines something the game registered. */
    private static DroppedAddon fresh(Path source, String name, List<BedrockPack> packs) {
        if (AddonRegistry.conflict(new PackSet(packs, List.of())).isPresent()) {
            return new DroppedAddon(source, name, packs, Verdict.AFTER_RESTART,
                Component.translatable("mcaddon.drop.after_restart"), List.of(), List.of());
        }
        return new DroppedAddon(source, name, packs, Verdict.NEW, Component.translatable("mcaddon.drop.new"),
            List.of(), List.of());
    }

    private static DroppedAddon refusing(Found one, Component message) {
        return new DroppedAddon(one.source(), one.name(), one.packs(), Verdict.REFUSED, message, List.of(), List.of());
    }

    private static DroppedAddon refused(Path source, String key, Object... arguments) {
        return new DroppedAddon(source, source.getFileName().toString(), List.of(), Verdict.REFUSED,
            Component.translatable(key, arguments), List.of(), List.of());
    }

    /**
     * This add-on with a warning for each script module this game does not provide and each pack it
     * needs that is neither installed nor among `offered`, which is what startup reports as well.
     */
    private DroppedAddon warnedAbout(Set<UUID> offered) {
        if (verdict == Verdict.REFUSED) return this;
        List<Component> found = new ArrayList<>();
        packs.forEach(pack -> {
            pack.manifest().moduleDependencies().stream()
                .filter(dependency -> !dependency.optional() && !ScriptHost.provides(dependency.moduleName()))
                .forEach(dependency -> found.add(Component.translatable("mcaddon.drop.warning.module",
                    dependency.moduleName())));
            pack.manifest().packDependencies().stream()
                .filter(dependency -> !offered.contains(dependency.uuid()))
                .forEach(dependency -> found.add(Component.translatable("mcaddon.drop.warning.pack",
                    dependency.uuid().toString())));
        });
        return new DroppedAddon(source, name, packs, verdict, message, replaces, List.copyOf(found));
    }

    /** What a player calls the add-on: its resource pack's name, else its first pack's, else the file's. */
    public String title() {
        return packs.stream().filter(pack -> pack.role() == PackRole.RESOURCE).findFirst()
            .or(() -> packs.stream().findFirst())
            .map(pack -> pack.displayName() + " " + pack.manifest().version())
            .orElse(source.getFileName().toString());
    }

    /** The add-on's icon: its resource pack's `pack_icon.png`, else another pack's, or null where none has one. */
    public Path icon() {
        return packs.stream().sorted(java.util.Comparator.comparing(pack -> pack.role() != PackRole.RESOURCE))
            .filter(pack -> pack.has("pack_icon.png"))
            .findFirst()
            .map(pack -> pack.file("pack_icon.png"))
            .orElse(null);
    }

    /** What a world's add-on list names this add-on by, the same pack its converted form is named after. */
    public UUID uuid() {
        return packs.stream().filter(pack -> pack.role() == PackRole.RESOURCE).findFirst()
            .or(() -> packs.stream().findFirst())
            .map(pack -> pack.manifest().uuid())
            .orElse(null);
    }

    /** Copies a new add-on, or one loaded at the next start, into `addons/` and returns its entry. */
    public Path install() throws IOException {
        Path target = McAddonPaths.addons().resolve(name);
        Files.createDirectories(target.getParent());
        Archives.copy(source, target);
        return target;
    }
}
