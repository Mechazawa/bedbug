package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Looks in one random direction for a while, which is `minecraft:behavior.random_look_around`.
 *
 * Java's `RandomLookAroundGoal` starts at a chance of 0.02 a check, looks anywhere round the circle
 * at eye height and holds the look for 20 to 39 ticks. Here the chance is `probability`, the bearing
 * lies between `min_angle_of_view_horizontal` and `max_angle_of_view_horizontal` measured from where
 * the body faced as the look began, and the look lasts `look_time` seconds.
 */
public final class LookAroundGoal extends Goal {
    private final Mob mob;
    private final double probability;
    private final Goals.Span time;
    private final double angleLow;
    private final double angleHigh;
    private double towardsX;
    private double towardsZ;
    private long lookUntil;

    public LookAroundGoal(Mob mob, JsonObject component) {
        this.mob = mob;
        this.probability = Json.number(component, "probability", 0.02);
        this.time = Goals.span(component, "look_time", 1, 2);
        this.angleLow = Json.number(component, "min_angle_of_view_horizontal", -180);
        this.angleHigh = Json.number(component, "max_angle_of_view_horizontal", 180);
        setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return mob.getRandom().nextDouble() < probability;
    }

    @Override
    public boolean canContinueToUse() {
        return mob.level().getGameTime() < lookUntil;
    }

    @Override
    public void start() {
        double turn = angleLow + mob.getRandom().nextDouble() * (angleHigh - angleLow);
        double bearing = Math.toRadians(mob.getYRot() + turn);
        towardsX = -Math.sin(bearing);
        towardsZ = Math.cos(bearing);
        lookUntil = mob.level().getGameTime() + time.roll(mob.getRandom());
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        mob.getLookControl().setLookAt(mob.getX() + towardsX, mob.getEyeY(), mob.getZ() + towardsZ);
    }
}
