package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import net.minecraft.world.level.material.FogType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The drawn fog against how the Bedrock client 1.26.65.1 has its current fog follow its target: set at
 * once as the camera's medium changes, `1 - 0.3^dt` of the way a frame in water and a hundredth of the
 * way a frame in the open air.
 */
class FollowedFogTest {
    private static final float TOLERANCE = 1e-3f;
    private static final float RENDER_DISTANCE = 320;
    private static final FogDefinition.Medium AIR = new FogDefinition.Medium(0.5f, 0.6f, 0.7f, 100, 300, false);
    private static final FogDefinition.Medium TRANSITION_START = new FogDefinition.Medium(0, 0, 0.1f, 0, 2, false);
    private static final FogDefinition.Medium WATER = new FogDefinition.Medium(0.1f, 0.2f, 0.9f, 0, 60, false);

    /** A second of real time leaves 0.3 of the gap, whether it is drawn in 20 frames or in 200. */
    @Test
    void inWaterTheFogKeepsThreeTenthsOfItsGapASecond() {
        for (int frames : new int[] {20, 200}) {
            FollowedFog fog = new FollowedFog();
            fog.follow(FogType.WATER, TRANSITION_START, true, 0, RENDER_DISTANCE);
            FogDefinition.Medium drawn = null;
            for (int frame = 0; frame < frames; frame++) {
                drawn = fog.follow(FogType.WATER, WATER, true, 1f / frames, RENDER_DISTANCE);
            }
            assertEquals(60 - 0.3f * 58, drawn.end(), TOLERANCE, frames + " frames over a second");
            assertEquals(0.9f - 0.3f * 0.8f, drawn.blue(), TOLERANCE, frames + " frames over a second");
        }
    }

    /** Going under water the fog starts where the transition starts, and coming out it takes the air's. */
    @Test
    void aChangeOfMediumSetsTheFogAtOnce() {
        FollowedFog fog = new FollowedFog();
        fog.follow(FogType.NONE, AIR, true, 0, RENDER_DISTANCE);
        fog.follow(FogType.NONE, AIR.mix(WATER, 0.5f), true, 1, RENDER_DISTANCE);
        assertEquals(TRANSITION_START, fog.follow(FogType.WATER, TRANSITION_START, true, 1, RENDER_DISTANCE));
        fog.follow(FogType.WATER, WATER, true, 1, RENDER_DISTANCE);
        assertEquals(AIR, fog.follow(FogType.NONE, AIR, true, 1, RENDER_DISTANCE));
    }

    /** In the open air the fog moves a hundredth of the way a frame, however long the frame took. */
    @Test
    void inTheAirTheFogMovesAHundredthAFrame() {
        FollowedFog fog = new FollowedFog();
        fog.follow(FogType.NONE, AIR, true, 0, RENDER_DISTANCE);
        FogDefinition.Medium target = new FogDefinition.Medium(0.5f, 0.6f, 0.7f, 0, 300, false);
        assertEquals(99, fog.follow(FogType.NONE, target, true, 5, RENDER_DISTANCE).start(), TOLERANCE);
        assertEquals(99, fog.follow(FogType.NONE, target, false, 5, RENDER_DISTANCE).start(), TOLERANCE);
    }

    /**
     * A start stated past the render distance's hold is what the fog follows, and the hold is put on
     * what is drawn: from 10 blocks toward 294.4 (Bedrock's `fog_default` at a render distance of 320)
     * the start reaches the 224 block hold after 139 frames, where following a held target would leave
     * it at 177 after 150 frames.
     */
    @Test
    void theAirFogFollowsTheStatedDistancesAndIsHeldAsItIsDrawn() {
        FogDefinition.Medium near = new FogDefinition.Medium(1, 1, 1, 10, 96, false);
        FogDefinition.Medium stated = new FogDefinition.Medium(1, 1, 1, 294.4f, 320, false);
        FollowedFog fog = new FollowedFog();
        fog.follow(FogType.NONE, near, true, 0, RENDER_DISTANCE);
        for (int frame = 0; frame < 40; frame++) fog.follow(FogType.NONE, stated, true, 0, RENDER_DISTANCE);
        assertEquals(294.4 - 284.4 * Math.pow(0.99, 40),
            fog.follow(FogType.NONE, stated, false, 0, RENDER_DISTANCE).start(), TOLERANCE);
        for (int frame = 40; frame < 150; frame++) fog.follow(FogType.NONE, stated, true, 0, RENDER_DISTANCE);
        assertEquals(224, fog.follow(FogType.NONE, stated, false, 0, RENDER_DISTANCE).start(), TOLERANCE);
    }

    /** The water fog follows its stated distances too, and its own limit is put on what is drawn. */
    @Test
    void theWaterFogFollowsTheStatedDistancesAndIsHeldAsItIsDrawn() {
        FollowedFog fog = new FollowedFog();
        fog.follow(FogType.WATER, new FogDefinition.Medium(0, 0, 0, 10, 60, false), true, 0, RENDER_DISTANCE);
        FogDefinition.Medium stated = new FogDefinition.Medium(0, 0, 0, 300, 300, false);
        assertEquals(118, fog.follow(FogType.WATER, stated, true, 1, RENDER_DISTANCE).start(), TOLERANCE);
    }
}
