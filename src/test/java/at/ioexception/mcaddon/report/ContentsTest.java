package at.ioexception.mcaddon.report;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The report says what an add-on adds in one sentence, leaving out what it adds none of. */
class ContentsTest {
    @Test
    void eachKindIsCountedAndTheLastJoinedWithAnd() {
        assertEquals("Adds 3 mobs, 1 item and a script.",
            new Compatibility.Contents(3, 1, 0, 0, true).sentence().english());
        assertEquals("Adds 1 block.", new Compatibility.Contents(0, 0, 1, 0, false).sentence().english());
    }

    @Test
    void anAddOnAddingNothingHasNoSentence() {
        assertNull(new Compatibility.Contents(0, 0, 0, 0, false).sentence());
    }
}
