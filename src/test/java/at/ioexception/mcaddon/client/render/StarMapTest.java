package at.ioexception.mcaddon.client.render;

import org.joml.Vector2f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Bedrock's star field laid into the sky probe's star map. */
class StarMapTest {
    /** The map holds the light of the stars: each texel's light over the solid angle it covers adds up to theirs. */
    @Test
    void theMapHoldsTheStarsLight() {
        float[] light = StarMap.texels();
        double held = 0;
        for (int row = 0; row < StarMap.SIZE; row++) {
            for (int column = 0; column < StarMap.SIZE; column++) {
                if (light[row * StarMap.SIZE + column] > 0) {
                    held += light[row * StarMap.SIZE + column] * solidAngle(column, row);
                }
            }
        }
        double stars = StarMap.meanLight() * 4 * Math.PI;
        assertEquals(1, held / stars, 0.03, "the map holds " + held + " of the stars' " + stars);
    }

    /** Every star lights the texel its middle lies in, so a star is drawn where the sky draws it. */
    @Test
    void everyStarLightsTheTexelItsMiddleLiesIn() {
        float[] light = StarMap.texels();
        for (StarMap.Star star : StarMap.stars()) {
            Vector2f middle = StarMap.octahedral(new Vector3f(star.centre()).normalize()).mul(StarMap.SIZE);
            int at = (int) Math.floor(middle.y) * StarMap.SIZE + (int) Math.floor(middle.x);
            assertTrue(light[at] > 0, () -> "the star at " + star.centre() + " leaves its texel dark");
        }
    }

    private static double solidAngle(int column, int row) {
        Vector3f low = StarMap.fromOctahedral(new Vector2f(column, row).div(StarMap.SIZE));
        Vector3f across = StarMap.fromOctahedral(new Vector2f(column + 1, row).div(StarMap.SIZE)).sub(low);
        Vector3f down = StarMap.fromOctahedral(new Vector2f(column, row + 1).div(StarMap.SIZE)).sub(low);
        return across.cross(down).length();
    }
}
