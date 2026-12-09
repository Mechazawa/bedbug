package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.EnumSet;

/**
 * Looks in one random direction for a while, which is `minecraft:behavior.random_look_around`, as the
 * Bedrock client runs it.
 *
 * The goal starts when a random number is below `probability`. The bearing lies between
 * `min_angle_of_view_horizontal` and `max_angle_of_view_horizontal` measured from where the body
 * faced as the look began, and the look lasts `look_time` ticks (the schema says seconds, which the
 * client does not follow): the low end plus a random whole number under the span, so 20 to 39 with the
 * defaults, the same as Java's `RandomLookAroundGoal`.
 */
public final class LookAroundGoal extends Goal {
    private final Mob mob;
    private final double probability;
    private final int timeLow;
    private final int timeHigh;
    private final double angleLow;
    private final double angleHigh;
    private double towardsX;
    private double towardsZ;
    private int lookLeft;

    public LookAroundGoal(Mob mob, JsonObject component) {
        this.mob = mob;
        this.probability = Json.number(component, "probability", 0.02);
        this.timeLow = (int) Goals.low(component, "look_time", 20);
        this.timeHigh = (int) Goals.high(component, "look_time", 40);
        this.angleLow = Json.number(component, "min_angle_of_view_horizontal", -180);
        this.angleHigh = Json.number(component, "max_angle_of_view_horizontal", 180);
        setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return mob.getRandom().nextFloat() < probability;
    }

    @Override
    public boolean canContinueToUse() {
        return lookLeft >= 0;
    }

    @Override
    public void start() {
        double turn = angleLow + mob.getRandom().nextDouble() * (angleHigh - angleLow);
        double bearing = Math.toRadians(mob.getYRot() + turn);
        towardsX = -Math.sin(bearing);
        towardsZ = Math.cos(bearing);
        lookLeft = timeHigh > timeLow ? timeLow + mob.getRandom().nextInt(timeHigh - timeLow) : timeLow;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        lookLeft -= 1;
        mob.getLookControl().setLookAt(mob.getX() + towardsX, mob.getEyeY(), mob.getZ() + towardsZ);
    }
}
