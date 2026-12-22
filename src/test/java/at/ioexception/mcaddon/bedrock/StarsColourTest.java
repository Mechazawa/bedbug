package at.ioexception.mcaddon.bedrock;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StarsColourTest {
    /** The values the Bedrock client uploaded, by the sun's angle (FINDINGS-RE section 92.3). */
    @Test
    void followsTheSunsAngle() {
        assertEquals(0, StarsColour.of(0, 0), 1e-6);
        assertEquals(0.00412f, StarsColour.of(85.436f, 0), 1e-4);
        assertEquals(0.0689f, StarsColour.of(93.473f, 0), 1e-3);
        assertEquals(0.4361f, StarsColour.of(109.997f, 0), 1e-3);
        assertEquals(0.5f, StarsColour.of(180, 0), 1e-6);
        assertEquals(0.0689f, StarsColour.of(266.523f, 0), 1e-3);
    }

    /** Rain cuts the strength before it is held at one, so light rain leaves a clear night's stars whole. */
    @Test
    void fadesInRain() {
        assertEquals(0.5f, StarsColour.of(180, 0.4f), 1e-6);
        assertEquals(0.3579f, StarsColour.of(180, 0.624f), 1e-3);
        assertEquals(0, StarsColour.of(180, 1), 1e-6);
    }
}
