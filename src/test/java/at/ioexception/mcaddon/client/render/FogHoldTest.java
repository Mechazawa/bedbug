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

    /**
     * Under water the end limit is `R - clamp(R / 2, 48, 160) + 36`: the client uploaded 196 blocks for
     * the end and 118 for the start at a render distance of 320.
     */
    @Test
    void theWaterFogIsHeldWithinItsOwnLimit() {
        float limit = PlayerFog.waterEndLimit(320);
        assertEquals(196, limit, TOLERANCE);
        FogDefinition.Medium held = PlayerFog.held(new FogDefinition.Medium(0, 0, 0, 300, 300, false), limit);
        assertEquals(118, held.start(), TOLERANCE);
        assertEquals(196, held.end(), TOLERANCE);
        assertEquals(68, PlayerFog.waterEndLimit(80), TOLERANCE);
    }

    /**
     * The water fog keeps `1 - d / 60` of its distances, `d` being how far the eye's block lies under
     * where the camera went in, and a third from 40 blocks down. A camera that went in at 61.62 keeps
     * 0.98967 at its own block, 0.48967 at 30.62 blocks down and a third further down.
     */
    @Test
    void theWaterFogShrinksWithTheDepthUnderWhereTheCameraWentIn() {
        assertEquals(1 - 0.62f / 60, PlayerFog.depthShare(61.62f, 61.62), 1e-5f);
        assertEquals(1 - 30.62f / 60, PlayerFog.depthShare(61.62f, 31.9), 1e-5f);
        assertEquals(1 / 3f, PlayerFog.depthShare(61.62f, 2.5), 1e-5f);
        assertEquals(1, PlayerFog.depthShare(61.62f, 70), 1e-5f);
    }

    private static float start(float renderDistance) {
        return PlayerFog.held(new FogDefinition.Medium(1, 1, 1, renderDistance, renderDistance, false), renderDistance)
            .start();
    }
}
