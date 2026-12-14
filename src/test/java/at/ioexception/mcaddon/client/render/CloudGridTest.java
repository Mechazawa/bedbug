package at.ioexception.mcaddon.client.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Bedrock 1.26.65.1's clouds drift 0.02 blocks a tick, a cell of 16 blocks every 800 ticks. */
class CloudGridTest {
    @Test
    void theColumnsDriftACellEvery800Ticks() {
        assertEquals(800, CloudGrid.TICKS_PER_CELL);
        assertEquals(0.5f, CloudGrid.driftCells(400), 1e-6);
        assertEquals(3.25f, CloudGrid.driftCells(2600), 1e-6);
    }

    @Test
    void theDriftComesRoundAfterAWholeNumberOfTextureWidths() {
        assertEquals(1.0f, CloudGrid.driftCells(4096L * 800L * 7 + 800), 1e-6);
        assertEquals(4095f, CloudGrid.driftCells(-800), 1e-3);
    }
}
