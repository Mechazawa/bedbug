package at.ioexception.mcaddon.resource;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackDiscovery;
import at.ioexception.mcaddon.pack.SemVer;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Of the add-ons of one drop, the newer copy of an add-on is weighed whole, and the dependency
 * warnings count only the packs that are held or install.
 */
class DroppedAddonTest {
    private static final UUID RESOURCES = UUID.randomUUID();
    private static final UUID BEHAVIOUR = UUID.randomUUID();

    @TempDir
    Path directory;

    /** A dropped copy, told apart from another of the same versions by its name. */
    private record Copy(String name, Map<UUID, SemVer> versions) {
    }

    @Test
    void theNewerCopyIsReadWhicheverWasDroppedFirst() {
        Copy older = new Copy("older", Map.of(RESOURCES, new SemVer(1, 0, 0), BEHAVIOUR, new SemVer(1, 0, 0)));
        Copy newer = new Copy("newer", Map.of(RESOURCES, new SemVer(1, 0, 0), BEHAVIOUR, new SemVer(2, 0, 0)));

        assertEquals(Set.of(older), DroppedAddon.twice(List.of(older, newer), Copy::versions));
        assertEquals(Set.of(older), DroppedAddon.twice(List.of(newer, older), Copy::versions));
    }

    @Test
    void ofCopiesOfOneVersionOrOfMixedVersionsTheFirstIsRead() {
        Map<UUID, SemVer> versions = Map.of(RESOURCES, new SemVer(1, 0, 0), BEHAVIOUR, new SemVer(2, 0, 0));
        Copy first = new Copy("first", versions);
        Copy same = new Copy("same", versions);
        Copy mixed = new Copy("mixed", Map.of(RESOURCES, new SemVer(2, 0, 0), BEHAVIOUR, new SemVer(1, 0, 0)));
        Copy other = new Copy("other", Map.of(UUID.randomUUID(), new SemVer(1, 0, 0)));

        assertEquals(Set.of(same, mixed), DroppedAddon.twice(List.of(first, same, mixed, other), Copy::versions));
    }

    @Test
    void aRefusedAddOnAnswersNoDependency() throws IOException {
        UUID library = UUID.randomUUID();
        DroppedAddon refused = addon("Refused.mcpack", DroppedAddon.Verdict.REFUSED, pack("resources", library));
        DroppedAddon needing = addon("Needing.mcpack", DroppedAddon.Verdict.NEW,
            pack("data", UUID.randomUUID(), library));

        assertEquals(1, DroppedAddon.warned(List.of(refused, needing), Set.of()).get(1).warnings().size());
        assertEquals(0, DroppedAddon.warned(List.of(refused, needing), Set.of(library)).get(1).warnings().size());

        DroppedAddon offered = addon("Offered.mcpack", DroppedAddon.Verdict.NEW, pack("resources", library));
        assertEquals(0, DroppedAddon.warned(List.of(offered, needing), Set.of()).get(1).warnings().size());
    }

    private DroppedAddon addon(String name, DroppedAddon.Verdict verdict, String manifest) throws IOException {
        Path folder = Files.createDirectories(directory.resolve(name));
        Files.writeString(folder.resolve("manifest.json"), manifest, StandardCharsets.UTF_8);
        List<BedrockPack> packs = PackDiscovery.read(folder, name, new ArrayList<>());
        return new DroppedAddon(folder, name, packs, verdict, Component.empty(), List.of(), List.of());
    }

    private static String pack(String type, UUID uuid, UUID... needed) {
        StringBuilder dependencies = new StringBuilder();
        for (UUID one : needed) {
            if (!dependencies.isEmpty()) dependencies.append(", ");
            dependencies.append("{\"uuid\": \"%s\", \"version\": [1, 0, 0]}".formatted(one));
        }
        return """
            {"format_version": 2, "header": {"name": "Pack", "uuid": "%s", "version": [1, 0, 0]},
             "modules": [{"type": "%s", "uuid": "%s", "version": [1, 0, 0]}], "dependencies": [%s]}
            """.formatted(uuid, type, UUID.randomUUID(), dependencies);
    }
}
