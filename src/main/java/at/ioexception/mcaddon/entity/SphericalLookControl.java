package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockUnits;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/**
 * `minecraft:spherical_look_control`: the head turns towards what a look behaviour asks for along
 * the shortest arc, yaw and pitch in one turn, at the average of the two speeds the behaviour gave.
 *
 * Past `reference_distance` the speed is scaled by that distance over the distance from the eyes to
 * the point looked at. The pitch never leaves `pitch_limits`. With nothing asked for, the head keeps
 * its direction, and a pitch outside the limits returns to the nearest one at `pitch_recovery_speed`
 * degrees a second. Java's own look control drops the pitch to level every tick nothing is asked for.
 */
//? if >=26.4 {
/*final class SphericalLookControl extends net.minecraft.world.entity.ai.control.StandardLookControl {
*///?} else {
final class SphericalLookControl extends net.minecraft.world.entity.ai.control.LookControl {
//?}
    private final JsonObject component;
    private final float lowestPitch;
    private final float highestPitch;
    private final float recovery;
    private final double referenceDistance;

    SphericalLookControl(Mob mob, JsonObject component) {
        super(mob);
        this.component = component;
        float low = (float) Goals.low(component, "pitch_limits", -90);
        float high = (float) Goals.high(component, "pitch_limits", 90);
        this.lowestPitch = Math.min(low, high);
        this.highestPitch = Math.max(low, high);
        this.recovery = (float) Json.number(component, "pitch_recovery_speed", 60) / BedrockUnits.TICKS_PER_SECOND;
        this.referenceDistance = Json.number(component, "reference_distance", 0);
    }

    /** Whether this control was built from the component body the entity carries now. */
    boolean builtFrom(JsonObject live) {
        return component == live;
    }

    @Override
    public void tick() {
        if (lookAtCooldown > 0) {
            lookAtCooldown--;
            turnTowardsWanted();
        } else {
            recoverPitch();
        }
        clampHeadRotationToBody();
    }

    private void turnTowardsWanted() {
        Vec3 towards = new Vec3(wantedX, wantedY, wantedZ).subtract(mob.getEyePosition());
        double distance = towards.length();
        if (distance < 1.0E-4) return;

        Vec3 wanted = towards.scale(1 / distance);
        Vec3 facing = Vec3.directionFromRotation(mob.getXRot(), mob.getYHeadRot());
        double apart = Math.acos(Math.clamp(facing.dot(wanted), -1.0, 1.0));
        double speed = (yMaxRotSpeed + xMaxRotAngle) / 2;
        if (referenceDistance > 0 && distance > referenceDistance) speed *= referenceDistance / distance;

        double step = Math.min(Math.toRadians(speed), apart);
        Vec3 turned = step >= apart ? wanted : slerp(facing, wanted, apart, step);
        float yaw = (float) (Mth.atan2(turned.z, turned.x) * Mth.RAD_TO_DEG) - 90;
        float pitch = (float) -(Mth.atan2(turned.y, turned.horizontalDistance()) * Mth.RAD_TO_DEG);
        mob.setYHeadRot(yaw);
        mob.setXRot(Math.clamp(pitch, lowestPitch, highestPitch));
    }

    /**
     * The direction `step` radians from `from` along the great circle to `to`. Two directions half a
     * circle apart have no one shortest arc, so the turn there is about the vertical.
     */
    private static Vec3 slerp(Vec3 from, Vec3 to, double apart, double step) {
        double sine = Math.sin(apart);
        if (sine < 1.0E-6) return from.yRot((float) step);

        return from.scale(Math.sin(apart - step) / sine).add(to.scale(Math.sin(step) / sine));
    }

    private void recoverPitch() {
        float pitch = mob.getXRot();
        float nearest = Math.clamp(pitch, lowestPitch, highestPitch);
        if (recovery <= 0 || pitch == nearest) return;

        mob.setXRot(pitch + Math.clamp(nearest - pitch, -recovery, recovery));
    }
}
