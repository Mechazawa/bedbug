package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockUnits;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Darts straight at the target's eyes and hits it on contact, `minecraft:behavior.charge_attack`.
 *
 * This is Java's vex charge with the pack's numbers. It starts at `success_rate` a tick while
 * nothing else steers the entity and the target is between `min_distance` and `max_distance`
 * away, aims at the target's eyes at `speed_multiplier` and makes its `sound_event`, aims again
 * each tick while the target is within `max_distance`, and ends with one hit once the two boxes
 * touch, or once it arrived with the target out of that distance. A walking move control lets go
 * of its aim each tick where the vex's own holds it, which is why the aim is renewed every tick.
 * Java's vex states Bedrock's defaults: a seventh a tick, more than two blocks, and aiming again
 * inside three.
 */
public final class VexChargeGoal extends Goal {
    private final AddonEntity mob;
    private final double minDistance;
    private final double maxDistance;
    private final double speed;
    private final double chance;
    private final String sound;
    private boolean charging;

    public VexChargeGoal(AddonEntity mob, JsonObject component) {
        this.mob = mob;
        this.minDistance = Json.number(component, "min_distance", 2);
        this.maxDistance = Json.number(component, "max_distance", 3);
        this.speed = Json.number(component, "speed_multiplier", 1);
        this.chance = BedrockUnits.chanceOverTicks(Json.number(component, "success_rate", 0.1428), ASKED_EVERY);
        this.sound = Json.text(component, "sound_event", "charge");
        setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    /** The selector asks an idle goal whether it can start every second tick. */
    private static final int ASKED_EVERY = 2;

    @Override
    public boolean canUse() {
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive() || mob.getMoveControl().hasWanted()) return false;

        double away = mob.distanceTo(target);
        return away >= minDistance && away <= maxDistance && mob.getRandom().nextDouble() < chance;
    }

    @Override
    public boolean canContinueToUse() {
        LivingEntity target = mob.getTarget();
        return charging && target != null && target.isAlive()
            && (mob.getMoveControl().hasWanted() || mob.distanceTo(target) < maxDistance);
    }

    @Override
    public void start() {
        aimAt(mob.getTarget());
        charging = true;
        mob.setValue("is_charging", true);
        mob.makeNoise(sound);
    }

    @Override
    public void stop() {
        charging = false;
        mob.setValue("is_charging", false);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        LivingEntity target = mob.getTarget();
        if (target == null) return;

        if (mob.getBoundingBox().intersects(target.getBoundingBox())) {
            if (mob.level() instanceof ServerLevel level) {
                PlatformMobs.hurt(target, level, mob.damageSources().mobAttack(mob),
                    (float) mob.getAttributeValue(Attributes.ATTACK_DAMAGE));
            }
            charging = false;
        } else if (mob.distanceTo(target) < maxDistance) {
            aimAt(target);
        }
    }

    private void aimAt(LivingEntity target) {
        Vec3 eyes = target.getEyePosition();
        mob.getMoveControl().setWantedPosition(eyes.x, eyes.y, eyes.z, speed);
    }
}
