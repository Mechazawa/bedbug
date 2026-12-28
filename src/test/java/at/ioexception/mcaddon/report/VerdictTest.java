package at.ioexception.mcaddon.report;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The worst fact about an add-on decides its verdict, and the verdict names that fact alone. */
class VerdictTest {
    private static List<Object> read(Verdict verdict) {
        return List.of(verdict.level(), verdict.english(), verdict.briefEnglish());
    }

    private static Verdict judge(boolean active, int notes, String start, int errors, boolean content, boolean newer) {
        return new Verdict.Facts(active, notes, start, errors, content, newer).verdict();
    }

    @Test
    void anAddOnWithNothingToReportWorks() {
        assertEquals(List.of(Verdict.Level.WORKS, "Works.", "works"),
            read(judge(true, 0, null, 0, true, false)));
    }

    @Test
    void differencesAreCountedBesideAWorkingVerdictAndNeverMakeItWorse() {
        assertEquals(List.of(Verdict.Level.WORKS, "Works. 1 small difference from Bedrock.", "works, 1 difference"),
            read(judge(true, 1, null, 0, true, false)));
        assertEquals(List.of(Verdict.Level.WORKS, "Works. 4 small differences from Bedrock.", "works, 4 differences"),
            read(judge(true, 4, null, 0, true, false)));
        assertEquals(List.of(Verdict.Level.WORKS, "Works. 30 differences from Bedrock.", "works, 30 differences"),
            read(judge(true, 30, null, 0, true, false)));
        assertEquals("Works.", judge(true, 4, null, 0, true, false).sentence().english());
    }

    @Test
    void aVerdictWorseThanWorkingCountsNoDifferences() {
        assertEquals(0, judge(true, 12, "SyntaxError", 0, true, false).differences());
        assertEquals("mostly works: script errors", judge(true, 12, null, 2, true, false).briefEnglish());
    }

    @Test
    void aScriptThatDidNotStartWinsOverAnyNote() {
        assertEquals(Verdict.Level.MOSTLY, judge(true, 12, "SyntaxError", 3, true, true).level());
        assertEquals("Mostly works: its script did not start.",
            judge(true, 12, "SyntaxError", 3, true, true).sentence().english());
    }

    @Test
    void anAddOnThatIsOnlyAScriptDoesNotWorkWithoutIt() {
        assertEquals(List.of(Verdict.Level.BROKEN, "Does not work: its script did not start.",
            "does not work: its script did not start"),
            read(judge(true, 0, "SyntaxError", 0, false, false)));
    }

    @Test
    void scriptErrorsAreCounted() {
        assertEquals("Mostly works: its script stopped once with an error.",
            judge(true, 2, null, 1, true, false).sentence().english());
        assertEquals("Mostly works: its script stopped 7 times with an error.",
            judge(true, 2, null, 7, false, false).sentence().english());
    }

    @Test
    void aPackForANewerBedrockIsNeverShownAsSimplyWorking() {
        assertEquals(List.of(Verdict.Level.CAUTION, "Works.", "works"),
            read(judge(true, 0, null, 0, true, true)));
        assertEquals(Verdict.Level.CAUTION, judge(true, 3, null, 0, true, true).level());
        assertEquals(Verdict.Level.MOSTLY, judge(true, 0, null, 2, true, true).level());
    }

    @Test
    void anAddOnTurnedOffSaysSoWhateverElseIsKnown() {
        assertEquals(Verdict.Level.OFF, judge(false, 5, "SyntaxError", 4, false, true).level());
    }

    @Test
    void aVerdictForANewerBedrockCrossesTheNetworkUnderTheNameEveryBuildOfTheProtocolReads() {
        Compatibility sent = new Compatibility("Newer 1.0.0", judge(true, 0, null, 0, true, true), List.of(),
            List.of(), List.of(), new Compatibility.Contents(0, 0, 0, 0, false));
        assertTrue(sent.encode().contains("\"level\":\"NOTES\""), sent.encode());
        assertEquals(Verdict.Level.CAUTION, Compatibility.decode(sent.encode()).verdict().level());
    }
}
