package at.ioexception.mcaddon.report;

import at.ioexception.mcaddon.util.LangText;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A report reaches a client as the server built it. */
class CompatibilityTest {
    @Test
    void aTextInsideAnotherSurvivesTheNetwork() {
        LangText problem = LangText.of("mcaddon.report.problem.script_start",
            LangText.of("mcaddon.report.start.missing", "main.js"));
        Compatibility sent = new Compatibility("Broken 1.0.0",
            new Verdict.Facts(true, 0, "main.js", 0, false, false).verdict(), List.of(problem), List.of(), List.of(),
            new Compatibility.Contents(0, 0, 0, 0, true));

        Compatibility received = Compatibility.decode(sent.encode());

        assertEquals("Its script did not start: main.js is not in the pack.", received.problems().get(0).english());
        assertEquals(sent, received);
    }
}
