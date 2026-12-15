package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import net.minecraft.world.level.material.FogType;

/**
 * The fog a frame is drawn with, following the fog in force as the Bedrock client 1.26.65.1 has its
 * current fog follow its target. On a frame where the camera's medium changed the fog is set at once:
 * going under water it starts where the water's transition starts, and coming out it takes the air's
 * fog. In water it moves `1 - 0.3^dt` of the way each drawn frame, `dt` the frame's seconds of real
 * time, and in the open air a hundredth of the way each drawn frame. In lava and powder snow it is
 * taken at once.
 */
final class FollowedFog {
    /** The share of the gap the water fog keeps over a second of real time. */
    static final double WATER_KEEPS_PER_SECOND = 0.3;
    /** How far the open air's fog moves toward its target once a drawn frame. */
    static final float AIR_PER_FRAME = 0.01f;

    private FogDefinition.Medium current;
    private FogType medium;

    /**
     * The fog drawn in `in` once `target` is in force. A call that is not the first of its frame
     * (`newFrame` false) moves nothing.
     */
    FogDefinition.Medium follow(FogType in, FogDefinition.Medium target, boolean newFrame, float frameSeconds) {
        if (in != medium || current == null || target == null || in != FogType.NONE && in != FogType.WATER) {
            return take(in, target);
        }
        if (!newFrame) return current;

        float weight = in == FogType.WATER ? 1 - (float) Math.pow(WATER_KEEPS_PER_SECOND, frameSeconds)
            : AIR_PER_FRAME;
        current = current.mix(target, weight);
        return current;
    }

    /** Takes `target` at once. */
    FogDefinition.Medium take(FogType in, FogDefinition.Medium target) {
        medium = in;
        current = target;
        return current;
    }

    /** Starts afresh, as in a new level: the next fog is taken at once. */
    void forget() {
        current = null;
    }
}
