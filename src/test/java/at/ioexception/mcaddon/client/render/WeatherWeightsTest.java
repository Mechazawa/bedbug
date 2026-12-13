package at.ioexception.mcaddon.client.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bedrock's weather weight against the client's own readings: a hundredth of the way to its target a
 * game tick, the target a fifth of the rain level for each precipitating place round the camera.
 */
class WeatherWeightsTest {
    @Test
    void fivePrecipitatingPlacesAtFullRainMakeTheWholeTarget() {
        assertEquals(1, WeatherWeights.target(5, 1), 1e-6);
        assertEquals(1, WeatherWeights.target(27, 1), 1e-6);
        assertEquals(0, WeatherWeights.target(0, 1), 1e-6);
        assertEquals(0.91f, WeatherWeights.target(13, 0.35f), 1e-6);
    }

    /**
     * The client read a clearing at 0.8392 and, 113 game ticks later with nothing falling, at 0.2642:
     * `0.8392 x 0.99^113`.
     */
    @Test
    void theWeightFallsByAHundredthOfItselfEachTick() {
        float weight = 0.8392f;
        for (int tick = 0; tick < 113; tick++) weight = WeatherWeights.advance(weight, 0);
        assertEquals(0.2700f, weight, 1e-3);
        assertEquals(0.2642f, weight, 0.01);
    }
}
