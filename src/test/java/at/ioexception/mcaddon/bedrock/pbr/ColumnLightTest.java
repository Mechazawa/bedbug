package at.ioexception.mcaddon.bedrock.pbr;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The texels Bedrock's weather occlusion map held in the captures of FINDINGS-RE section 93.1: levels 4
 * and 6 gave intensity 1 with shares (11, 7, 4) and intensity 2 with (12, 8, 5), and level 1 the
 * hundreds of intensity 1 texels with no colour.
 */
class ColumnLightTest {
    @Test
    void eachLevelIsQuantisedAsTheCapturedTexels() {
        assertEquals(new ColumnLight(1, 0, 0, 0), ColumnLight.of(0));
        assertEquals(new ColumnLight(1, 0, 0, 0), ColumnLight.of(1));
        assertEquals(new ColumnLight(1, 2, 1, 1), ColumnLight.of(2));
        assertEquals(new ColumnLight(1, 11, 7, 4), ColumnLight.of(4));
        assertEquals(new ColumnLight(2, 12, 8, 5), ColumnLight.of(6));
        assertEquals(new ColumnLight(11, 14, 14, 14), ColumnLight.of(15));
    }

    /** A full block light comes back at 0.978 of the warm curve's white. */
    @Test
    void aFullLevelComesBackUnderWhite() {
        float full = 6 * 11 / 63f * 14 / 15f;
        assertArrayEquals(new float[] {full, full, full}, ColumnLight.of(15).light(), 1e-6f);
    }
}
