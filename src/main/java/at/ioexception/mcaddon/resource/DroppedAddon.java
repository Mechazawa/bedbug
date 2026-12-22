package at.ioexception.mcaddon.resource;

import at.ioexception.mcaddon.pack.Archives;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.pack.PackDiscovery;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.pack.PackRole;
import at.ioexception.mcaddon.pack.PackSet;
import at.ioexception.mcaddon.pack.PendingUpdates;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.registry.AddonRegistry;
import at.ioexception.mcaddon.script.ScriptHost;
import at.ioexception.mcaddon.util.LangText;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
 * @param replaces the entry of `addons/` an update takes the place of, or null
 * @param warnings what the add-on asks for that this game cannot give it, which does not stop it installing
 */
public record DroppedAddon(Path source, String name, List<BedrockPack> packs, Verdict verdict, Component message,
    String replaces, List<Component> warnings) {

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

    /** Every dropped file read, in the order dropped. A copy of an add-on dropped earlier in the list is refused. */
    public static List<DroppedAddon> read(List<Path> dropped) {
        AddonSet installed = ActiveAddons.installed();
        Map<UUID, BedrockPack> byUuid = installed.packs().packs().stream()
            .collect(Collectors.toMap(pack -> pack.manifest().uuid(), Function.identity(), (first, second) -> first));
        List<DroppedAddon> read = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (Path source : dropped) {
            DroppedAddon addon = readOne(source, byUuid, seen);
            addon.packs().forEach(pack -> seen.add(pack.manifest().uuid()));
            read.add(addon);
        }
        Set<UUID> offered = new HashSet<>(byUuid.keySet());
        offered.addAll(seen);
        return read.stream().map(addon -> addon.warnedAbout(offered)).toList();
    }

    private static DroppedAddon readOne(Path source, Map<UUID, BedrockPack> installed, Set<UUID> seen) {
        String file = source.getFileName().toString();
        String name = McAddonPaths.free(McAddonPaths.addons(), file).getFileName().toString();
        List<LangText> problems = new ArrayList<>();
        List<BedrockPack> packs = PackDiscovery.read(source, name, problems);
        if (packs.isEmpty()) {
            return problems.isEmpty() ? refused(source, "mcaddon.drop.refused.kind")
                : refused(source, "mcaddon.drop.refused.because", problems.get(0).replacing(name, file).component());
        }
        if (packs.stream().anyMatch(pack -> seen.contains(pack.manifest().uuid()))) {
            return new DroppedAddon(source, name, packs, Verdict.REFUSED,
                Component.translatable("mcaddon.drop.refused.twice"), null, List.of());
        }

        Optional<BedrockPack> old = packs.stream().map(pack -> installed.get(pack.manifest().uuid()))
            .filter(java.util.Objects::nonNull).findFirst();
        if (old.isPresent()) return replacing(source, name, packs, old.get());

        if (AddonRegistry.conflict(new PackSet(packs, List.of())).isPresent()) {
            return new DroppedAddon(source, name, packs, Verdict.AFTER_RESTART,
                Component.translatable("mcaddon.drop.after_restart"), null, List.of());
        }
        return new DroppedAddon(source, name, packs, Verdict.NEW, Component.translatable("mcaddon.drop.new"), null,
            List.of());
    }

    /**
     * A copy of an installed add-on. The same bytes are installed already, an older version is
     * refused, and the same or a newer version is an update: an author may change a pack without
     * raising its version.
     */
    private static DroppedAddon replacing(Path source, String name, List<BedrockPack> packs, BedrockPack old) {
        String archive = packs.get(0).archive();
        if (archive != null && archive.equals(old.archive())) {
            return new DroppedAddon(source, name, packs, Verdict.REFUSED,
                Component.translatable("mcaddon.drop.refused.installed"), null, List.of());
        }
        PackManifest manifest = packs.get(0).manifest();
        if (manifest.version().compareTo(old.manifest().version()) < 0) {
            return new DroppedAddon(source, name, packs, Verdict.REFUSED,
                Component.translatable("mcaddon.drop.refused.older", old.manifest().version().toString()), null,
                List.of());
        }
        return new DroppedAddon(source, name, packs, Verdict.UPDATE, Component.translatable("mcaddon.drop.update",
            old.manifest().version().toString(), manifest.version().toString()), old.origin(), List.of());
    }

    private static DroppedAddon refused(Path source, String key, Object... arguments) {
        return new DroppedAddon(source, source.getFileName().toString(), List.of(), Verdict.REFUSED,
            Component.translatable(key, arguments), null, List.of());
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

    /**
     * Puts the add-on where it takes effect: a new one in `addons/`, whose entry is returned, and an
     * update in the queue for the next start, which returns null.
     */
    public Path install() throws IOException {
        if (verdict == Verdict.UPDATE) {
            PendingUpdates.stage(McAddonPaths.cache(), source, replaces);
            return null;
        }
        Path target = McAddonPaths.addons().resolve(name);
        Files.createDirectories(target.getParent());
        Archives.copy(source, target);
        return target;
    }
}
