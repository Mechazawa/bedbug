package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The open air's fog held inside the render distance, against the limits Bedrock works out from it:
 * the start at no more than `R - clamp((R - 40) / 2, 4, 96)` and the end at no more than `R`.
 */
class FogHoldTest {
    private static final float TOLERANCE = 1e-3f;

    @Test
    void theStartIsHeldWithinTheRenderDistancesLastStretch() {
        assertEquals(224, start(320), TOLERANCE);
        assertEquals(288, start(384), TOLERANCE);
        assertEquals(52, start(64), TOLERANCE);
        assertEquals(44, start(48), TOLERANCE);
    }

    @Test
    void aFogNearerThanTheLimitsKeepsItsDistancesAndTheEndStopsAtTheRenderDistance() {
        FogDefinition.Medium held = PlayerFog.held(new FogDefinition.Medium(0.4f, 0.4f, 0.4f, 73.6f, 500, false), 320);
        assertEquals(73.6f, held.start(), TOLERANCE);
        assertEquals(320, held.end(), TOLERANCE);
        assertEquals(0.4f, held.red(), TOLERANCE);
    }

    private static float start(float renderDistance) {
        return PlayerFog.held(new FogDefinition.Medium(1, 1, 1, renderDistance, renderDistance, false), renderDistance)
            .start();
    }
}
