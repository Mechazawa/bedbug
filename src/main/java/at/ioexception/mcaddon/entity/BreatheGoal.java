package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.function.Predicate;

/**
 * `minecraft:behavior.swim_up_for_breath`: Java's `BreathAirGoal` with the pack's search box, speed
 * and liquid. The nearest air block with a block of `material_type` under it, within `search_radius`
 * across and `search_height` up, is swum to; with none, the spot `search_height` straight up.
 */
final class BreatheGoal extends Goal {
    /** Java's dolphin and turtle go up for air with seven seconds of it left. */
    private static final int AIR_LEFT = 140;

    /** The push Java's goal adds each tick on top of the path. */
    private static final float PUSH = 0.02f;

    private final AddonEntity mob;
    private final Predicate<FluidState> under;
    private final int height;
    private final int radius;
    private final double speed;

    BreatheGoal(AddonEntity mob, JsonObject component) {
        this.mob = mob;
        this.under = switch (Json.text(component, "material_type", "water").toLowerCase(java.util.Locale.ROOT)) {
            case "lava" -> fluid -> fluid.is(FluidTags.LAVA);
            case "any" -> fluid -> !fluid.isEmpty();
            default -> fluid -> fluid.is(FluidTags.WATER);
        };
        this.height = (int) Goals.number(component, "search_height", 16);
        this.radius = (int) Goals.number(component, "search_radius", 4);
        this.speed = Goals.number(component, "speed_mod", 1.4);
        setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return mob.getAirSupply() < AIR_LEFT;
    }

    @Override
    public boolean isInterruptable() {
        return false;
    }

    @Override
    public void start() {
        mob.getNavigation().stop();
        swimUp();
    }

    @Override
    public void tick() {
        if (mob.getNavigation().isDone()) swimUp();
        mob.moveRelative(PUSH, new Vec3(mob.xxa, mob.yya, mob.zza));
        mob.move(MoverType.SELF, mob.getDeltaMovement());
    }

    private void swimUp() {
        BlockPos from = mob.blockPosition();
        BlockPos air = BlockPos.betweenClosedStream(from.offset(-radius, 0, -radius),
                from.offset(radius, height, radius))
            .filter(at -> Math.hypot(at.getX() - from.getX(), at.getZ() - from.getZ()) <= radius)
            .filter(at -> mob.level().getBlockState(at).isAir() && under.test(mob.level().getFluidState(at.below())))
            .map(BlockPos::immutable)
            .min(Comparator.comparingDouble(at -> at.distSqr(from)))
            .orElse(from.above(height));
        mob.getNavigation().moveTo(air.getX() + 0.5, air.getY(), air.getZ() + 0.5, speed);
    }
}
