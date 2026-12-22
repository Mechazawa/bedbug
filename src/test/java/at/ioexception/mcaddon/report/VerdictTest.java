package at.ioexception.mcaddon.report;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The worst fact about an add-on decides its verdict, and the verdict names that fact alone. */
class VerdictTest {
    private static List<Object> read(Verdict verdict) {
        return List.of(verdict.level(), verdict.sentence().english(), verdict.brief().english());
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
    void ignoredThingsAreCountedAndNeverMakeItWorse() {
        assertEquals(List.of(Verdict.Level.NOTES, "Works. 1 small thing is ignored.", "works, 1 note"),
            read(judge(true, 1, null, 0, true, false)));
        assertEquals(List.of(Verdict.Level.NOTES, "Works. 4 small things are ignored.", "works, 4 notes"),
            read(judge(true, 4, null, 0, true, false)));
        assertEquals(List.of(Verdict.Level.NOTES, "Works, with 30 things ignored.", "works, 30 notes"),
            read(judge(true, 30, null, 0, true, false)));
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
        assertEquals(List.of(Verdict.Level.NOTES, "Works.", "works"),
            read(judge(true, 0, null, 0, true, true)));
        assertEquals(Verdict.Level.MOSTLY, judge(true, 0, null, 2, true, true).level());
    }

    @Test
    void anAddOnTurnedOffSaysSoWhateverElseIsKnown() {
        assertEquals(Verdict.Level.OFF, judge(false, 5, "SyntaxError", 4, false, true).level());
    }
}
