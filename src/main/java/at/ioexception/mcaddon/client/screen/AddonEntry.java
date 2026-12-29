package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.client.AddonSession;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.pack.PackRole;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.report.Compatibility;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * One add-on as the add-on screens show it: the file's resource pack and the behaviour packs that
 * came out of the same file, and whether this game is playing with it now.
 *
 * An add-on the player installed is listed whether it is active or not, and so is one a server
 * handed over for this visit, which is active and not installed, and one installed while this world
 * is open, which registers once it closes.
 */
record AddonEntry(ConvertedPack converted, boolean active) {

    static List<AddonEntry> loaded() {
        List<java.nio.file.Path> active = ActiveAddons.active().converted().stream().map(ConvertedPack::root).toList();
        return Stream.concat(ActiveAddons.loaded().stream(), AddonSession.waiting().stream())
            .map(converted -> new AddonEntry(converted, active.contains(converted.root())))
            .toList();
    }

    /** What a world's add-on list names this add-on by. */
    java.util.UUID uuid() {
        return converted.pack().manifest().uuid();
    }

    /** The authors the first pack naming any gives. */
    List<String> authors() {
        return converted.packs().stream()
            .map(pack -> pack.manifest().metadata().authors())
            .filter(authors -> !authors.isEmpty())
            .findFirst()
            .orElse(List.of());
    }

    /**
     * Each pack's description translated through its own texts, the behaviour packs' first, leaving out
     * a pack that states none or repeats one already listed.
     *
     * Bedrock lists the two kinds of pack apart, each under its own description, and the behaviour pack
     * is the one that says what the add-on does.
     */
    List<String> descriptions() {
        return Stream.concat(converted.behaviours().stream(), Stream.of(converted.pack()))
            .map(pack -> pack.text(pack.manifest().description()))
            .filter(text -> text != null && !text.isBlank())
            .distinct()
            .toList();
    }

    /** Whether the add-on was installed while this world is open and registers once it closes. */
    boolean waiting() {
        return AddonSession.waiting().contains(converted);
    }

    /**
     * How well the add-on works as this client sees it: against the set a world or a server plays
     * while one is open, and with no world open as an add-on no world has switched off.
     */
    Compatibility report() {
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
        return Compatibility.of(converted, client.getConnection() != null ? ActiveAddons.active() : null,
            client.getSingleplayerServer());
    }

    /**
     * Each pack by kind, name and version with its modules under it, the lines the Compatibility
     * screen's details start with.
     */
    List<String> packLines() {
        return converted.packs().stream().flatMap(pack -> Stream.concat(
                Stream.of(Component.translatable(pack.role() == PackRole.RESOURCE ? "mcaddon.addons.pack.resources"
                    : "mcaddon.addons.pack.behaviour", pack.displayName() + " " + pack.manifest().version())
                    .getString()),
                pack.manifest().modules().stream().flatMap(AddonEntry::moduleLines)))
            .toList();
    }

    private static Stream<String> moduleLines(PackManifest.Module module) {
        String type = module.type().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        String version = module.version() == null ? "" : module.version().toString();
        String line = Component.translatable("mcaddon.addons.module", type, version).getString().stripTrailing();
        return module.description() == null || module.description().isBlank() ? Stream.of(line)
            : Stream.of(line, module.description());
    }

    boolean hasSettings() {
        return converted.packs().stream().anyMatch(pack -> !pack.manifest().settings().isEmpty());
    }
}
