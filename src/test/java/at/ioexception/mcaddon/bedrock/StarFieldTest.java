package at.ioexception.mcaddon.bedrock;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StarFieldTest {
    /** The reference generator's first output and its ten thousandth for the default seed of 5489. */
    @Test
    void theTwisterIsTheReferenceGenerator() {
        StarField.Twister twister = new StarField.Twister(5489);
        assertEquals(3499211612L, twister.next());
        IntStream.range(1, 9999).forEach(drawn -> twister.next());
        assertEquals(4123659995L, twister.next());
    }

    /** FINDINGS-RE 117.3 counts 748 stars in Bedrock's buffer, each with an alpha from 178 to 254. */
    @Test
    void theFieldKeepsBedrocksSevenHundredAndFortyEightStars() {
        assertEquals(748, StarField.STARS.size());
        assertTrue(StarField.STARS.stream().allMatch(star -> star.alpha() >= 178 && star.alpha() <= 254));
        assertTrue(StarField.STARS.stream().allMatch(star -> Math.abs(star.centre().length() - 100) < 1e-3));
    }

    /** Java's loop fed by {@link StarField.Draws} lays out the stars of the field, turns included. */
    @Test
    void javasLoopFedTheDrawsLaysOutTheSameStars() {
        StarField.Draws draws = new StarField.Draws();
        int kept = 0;
        for (int i = 0; i < StarField.TRIES; i++) {
            float x = draws.position() * 2 - 1;
            float y = draws.position() * 2 - 1;
            float z = draws.position() * 2 - 1;
            float halfWidth = 0.15f + draws.position() * 0.1f;
            float lengthSquared = x * x + y * y + z * z;
            if (lengthSquared <= 0.010000001f || lengthSquared >= 1) continue;
            float turn = (float) (draws.turn() * (float) Math.PI * 2);
            StarField.Star star = StarField.STARS.get(kept++);
            assertEquals(star.halfWidth(), halfWidth);
            assertEquals(star.turn(), turn);
            assertEquals(new Vector3f(x, y, z).normalize(StarField.DISTANCE), star.centre());
        }
        assertEquals(StarField.STARS.size(), kept);
    }
}
