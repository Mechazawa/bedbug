package at.ioexception.mcaddon.client.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bedrock's weather weights: the tint weight follows the weather by 49.8 seconds, and the fog weight
 * follows the tint weight by 99 seconds, so the fog lags the colours.
 */
class WeatherWeightsTest {
    private static final double TICK = 0.05;

    /**
     * From clear weather, 49.8 seconds of rain take the tint weight to `1 - 1/e`, and the fog weight
     * then trails it. Once the rain stops, the tint weight falls by `1/e` in another 49.8 seconds.
     */
    @Test
    void theTintFollowsTheRainAndTheFogTheTint() {
        WeatherWeights.advance(0, 10_000);
        run(1, 49.8);
        assertEquals(1 - Math.exp(-1), WeatherWeights.tint(), 1e-3);
        assertTrue(WeatherWeights.fog() < WeatherWeights.tint() / 2, () -> "the fog weight " + WeatherWeights.fog()
            + " keeps up with the tint weight " + WeatherWeights.tint() + ".");

        float raining = WeatherWeights.tint();
        run(0, 49.8);
        assertEquals(raining * Math.exp(-1), WeatherWeights.tint(), 1e-3);
    }

    private static void run(float target, double seconds) {
        for (double passed = 0; passed < seconds - TICK / 2; passed += TICK) WeatherWeights.advance(target, TICK);
    }
}
