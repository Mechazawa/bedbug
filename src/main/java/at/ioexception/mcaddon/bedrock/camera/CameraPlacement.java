package at.ioexception.mcaddon.bedrock.camera;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Where one frame's camera sits and which way it looks.
 *
 * `detached` is the game's own word for a camera that is away from the player's eyes, which is what
 * decides whether the player's own body is drawn. `roll` turns the view about its own forward axis,
 * in degrees: a positive roll tilts the top of the view towards its right.
 */
public record CameraPlacement(Vec3 position, float xRot, float yRot, boolean detached, float roll) {
    public CameraPlacement(Vec3 position, float xRot, float yRot, boolean detached) {
        this(position, xRot, yRot, detached, 0f);
    }

    /**
     * Part of the way from here to another placement.
     *
     * The yaw and the roll take the short way round, so a turn from 350 to 10 passes through zero rather than
     * spinning the long way. A blend counts as detached whenever either end is, because the camera
     * is away from the eyes for every frame in between.
     */
    public CameraPlacement blend(CameraPlacement to, float progress) {
        return new CameraPlacement(
            new Vec3(position.x + (to.position().x - position.x) * progress,
                position.y + (to.position().y - position.y) * progress,
                position.z + (to.position().z - position.z) * progress),
            xRot + Mth.wrapDegrees(to.xRot() - xRot) * progress,
            yRot + Mth.wrapDegrees(to.yRot() - yRot) * progress,
            detached || to.detached(), roll + Mth.wrapDegrees(to.roll() - roll) * progress);
    }

    /**
     * This placement turned to look at a point, by the angles `/teleport ... facing` would turn a
     * player by: due south is a yaw of 0, east -90, and a point below is a positive pitch.
     */
    public CameraPlacement turnedTo(Vec3 point) {
        Vec3 towards = point.subtract(position);
        double across = Math.sqrt(towards.x * towards.x + towards.z * towards.z);
        return new CameraPlacement(position, (float) -Math.toDegrees(Math.atan2(towards.y, across)),
            Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(towards.z, towards.x)) - 90f), detached, roll);
    }

    /**
     * This placement moved towards `centre` until no block stands between the two, the way Java pulls
     * its third person camera in: eight rays from the corners of a box a fifth of a block wide round
     * `centre`, each cast as far as the camera stands, and the nearest hit decides.
     */
    public CameraPlacement pulledIn(Vec3 centre, BlockGetter level, Entity viewer) {
        Vec3 out = position.subtract(centre);
        double reach = out.length();
        if (reach < 1e-6) return this;

        for (int corner = 0; corner < 8; corner++) {
            Vec3 from = centre.add(((corner & 1) * 2 - 1) * 0.1, ((corner >> 1 & 1) * 2 - 1) * 0.1,
                ((corner >> 2 & 1) * 2 - 1) * 0.1);
            HitResult hit = level.clip(new ClipContext(from, from.add(out.scale(reach / out.length())),
                ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, viewer));
            if (hit.getType() != HitResult.Type.MISS) {
                reach = Math.min(reach, hit.getLocation().distanceTo(centre));
            }
        }
        return new CameraPlacement(centre.add(out.normalize().scale(reach)), xRot, yRot, detached, roll);
    }
}
