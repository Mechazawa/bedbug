package at.ioexception.mcaddon.script;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.util.Json;
import at.ioexception.mcaddon.util.LangText;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A script that did not start, or that stopped with an error, is held against the pack it came from. */
class ScriptCoverageTest {
    private static final String FIRST = "11111111-2222-3333-4444-555555555555";
    private static final String SECOND = "66666666-7777-8888-9999-000000000000";

    @TempDir
    Path root;

    @Test
    void anErrorIsCountedAgainstThePackWhoseScriptItsStackNames() throws IOException {
        BedrockPack first = pack(FIRST);
        BedrockPack second = pack(SECOND);
        ScriptCoverage coverage = new ScriptCoverage(List.of(first, second));

        coverage.failed("Error: thrown on purpose", "Error: thrown on purpose\n    at <anonymous> (file:///"
            + SECOND + "/scripts/main.js:4)\n    at file:///minecraft_server.js:10");
        coverage.didNotStart(first, LangText.of("mcaddon.report.start.error", "SyntaxError: unexpected token"));

        assertEquals(1, coverage.notes(second).errors());
        assertEquals("Error: thrown on purpose", coverage.notes(second).lastError());
        assertNull(coverage.notes(second).startFailure());
        assertEquals(0, coverage.notes(first).errors());
        assertEquals("SyntaxError: unexpected token", coverage.notes(first).startFailure().english());
        assertTrue(coverage.report(first).get(0).startsWith("The script did not start"));
    }

    private BedrockPack pack(String uuid) throws IOException {
        return new BedrockPack(root, PackManifest.tryFrom(Json.parse(new ByteArrayInputStream("""
            {"header": {"uuid": "%s", "version": [1, 0, 0]}}
            """.formatted(uuid).getBytes(StandardCharsets.UTF_8))).getAsJsonObject()), "test");
    }
}
