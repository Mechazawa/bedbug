package at.ioexception.mcaddon.pack;

import at.ioexception.mcaddon.util.LangText;
import at.ioexception.mcaddon.util.Json;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Two entries of `addons/` holding one add-on load it once: the higher version, with the other entry
 * named as an ignored copy, so two versions never load side by side under one namespace.
 */
class PackDiscoveryTest {
    private static final String BEHAVIOUR = "00000000-0000-0000-0000-000000000001";
    private static final String RESOURCES = "00000000-0000-0000-0000-000000000002";
    private static final String OTHER = "00000000-0000-0000-0000-000000000003";

    private final List<LangText> problems = new ArrayList<>();

    @Test
    void anOlderCopyOfAnAddOnIsIgnored() {
        List<BedrockPack> kept = PackDiscovery.newestCopies(List.of(
            pack("Mobs v1.mcaddon", BEHAVIOUR, "data", "1, 0, 0"),
            pack("Mobs v1.mcaddon", RESOURCES, "resources", "1, 0, 0"),
            pack("Mobs v2.mcaddon", BEHAVIOUR, "data", "1, 0, 1"),
            pack("Mobs v2.mcaddon", RESOURCES, "resources", "1, 0, 1"),
            pack("Tools.mcaddon", OTHER, "data", "1, 0, 0")), problems);

        assertEquals(List.of("Mobs v2.mcaddon", "Mobs v2.mcaddon", "Tools.mcaddon"),
            kept.stream().map(BedrockPack::origin).toList());
        assertEquals(List.of("Mobs v1.mcaddon is an older copy of Mobs (version 1.0.0) and is ignored. "
            + "Mobs v2.mcaddon holds version 1.0.1."),
            problems.stream().map(LangText::english).toList());
    }

    @Test
    void aSecondCopyOfOneVersionIsIgnored() {
        List<BedrockPack> kept = PackDiscovery.newestCopies(List.of(
            pack("Mobs (2).mcaddon", BEHAVIOUR, "data", "1, 0, 0"),
            pack("Mobs.mcaddon", BEHAVIOUR, "data", "1, 0, 0")), problems);

        assertEquals(List.of("Mobs (2).mcaddon"), kept.stream().map(BedrockPack::origin).toList());
        assertEquals(List.of("Mobs.mcaddon is a second copy of Mobs 1.0.0, which is also in Mobs (2).mcaddon. "
            + "Bedbug ignores the second copy. Delete one of the two files."),
            problems.stream().map(LangText::english).toList());
    }

    private static BedrockPack pack(String origin, String uuid, String module, String version) {
        String json = """
            {
              "header": {"uuid": "%s", "name": "Mobs", "version": [%s]},
              "modules": [{"type": "%s", "uuid": "%s", "version": [1, 0, 0]}]
            }
            """.formatted(uuid, version, module, uuid);
        try {
            return new BedrockPack(Path.of(origin), PackManifest.tryFrom(
                Json.parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))).getAsJsonObject()), origin);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
