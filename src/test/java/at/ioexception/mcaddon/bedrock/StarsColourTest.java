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

    /** Three times the rain level cuts the strength before it is held at one, and a third of it ends the stars. */
    @Test
    void fadesInRain() {
        assertEquals(0.5f, StarsColour.of(180, 5 / 27f), 1e-6);
        assertEquals(0.1582f, StarsColour.of(180, 0.25f), 1e-4);
        assertEquals(0.03375f, StarsColour.of(93.473f, 0.1f), 1e-4);
        assertEquals(0.06978f, StarsColour.of(109.997f, 0.2f), 1e-4);
        assertEquals(0, StarsColour.of(180, 1 / 3f), 0);
        assertEquals(0, StarsColour.of(180, 1), 0);
    }
}
