package at.ioexception.mcaddon.bedrock.camera;

import net.minecraft.world.phys.Vec3;

/**
 * What `/camera set` and `Camera.setCamera` state over the preset they name. Every part is null, or
 * zero seconds with no easing, where nothing was stated.
 *
 * `viewX`, `viewY` and `entityOffset` are the two offsets an orbit camera takes. `resets` is the
 * `default` word, which drops the position and turn kept for the preset.
 */
public record CameraRequest(Vec3 position, Float xRot, Float yRot, Vec3 facing, float seconds, Easing easing,
    Float viewX, Float viewY, Vec3 entityOffset, boolean resets) {

    public static final CameraRequest NOTHING =
        new CameraRequest(null, null, null, null, 0f, null, null, null, null, false);

    /** A position or a point to face, which only a camera that stands still takes. */
    public boolean places() {
        return position != null || facing != null;
    }

    public boolean offsets() {
        return viewX != null || viewY != null || entityOffset != null;
    }

    /**
     * This request with the position and the turn `kept` holds wherever this one states none. A
     * rotation and a point to face are one turn, so stating either replaces both.
     */
    public CameraRequest over(CameraRequest kept) {
        boolean turns = xRot != null || yRot != null || facing != null;
        return new CameraRequest(position == null ? kept.position : position, turns ? xRot : kept.xRot,
            turns ? yRot : kept.yRot, turns ? facing : kept.facing, seconds, easing, viewX, viewY, entityOffset,
            resets);
    }
}
