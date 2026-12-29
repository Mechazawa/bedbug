package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.Goal;

import java.util.Comparator;
import java.util.EnumSet;

/**
 * Walks to another of its kind that is also in the mood, and leaves a child where the two of them meet.
 *
 * Bedrock splits breeding in two: `minecraft:breedable` is the food and what is born, and
 * `minecraft:behavior.breed` is the pair finding each other. Java writes both halves into `Animal`,
 * which a pack's entity is not one of, so the walking and the birth happen here.
 */
public final class BreedGoal extends Goal {
    /** How far a willing pair will look for each other, which is Java's own courtship range. */
    private static final double SEARCH_RANGE = 8;

    /** How close the two have to stand before there is a child. */
    private static final double TOUCHING = 2;

    private final AddonEntity mob;
    private final double speed;
    private AddonEntity mate;

    public BreedGoal(AddonEntity mob, JsonObject component) {
        this.mob = mob;
        this.speed = Json.number(component, "speed_multiplier", 1);
        setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (!mob.breeding().inTheMood()) return false;

        mate = mob.level().getEntitiesOfClass(AddonEntity.class,
                mob.getBoundingBox().inflate(SEARCH_RANGE)).stream()
            .filter(other -> other != mob && other.breeding().inTheMood()
                && (other.getType() == mob.getType() || mob.breeding().pairsWith(other)))
            .min(Comparator.comparingDouble(mob::distanceToSqr))
            .orElse(null);
        return mate != null;
    }

    @Override
    public boolean canContinueToUse() {
        return mate != null && mate.isAlive() && mob.breeding().inTheMood() && mate.breeding().inTheMood();
    }

    @Override
    public void tick() {
        if (mate == null) return;

        mob.getLookControl().setLookAt(mate, 30f, 30f);
        if (mob.distanceTo(mate) > TOUCHING) {
            mob.getNavigation().moveTo(mate, speed);
            return;
        }

        mob.getNavigation().stop();
        bear();
    }

    /**
     * Puts the child where the pair stand, unless breeding made the entity pregnant instead, and
     * leaves both of them resting.
     */
    private void bear() {
        if (!(mob.level() instanceof ServerLevel level)) return;

        mate.breeding().rest();
        if (!mob.breeding().conceive(mate)) {
            mate = null;
            return;
        }

        EntityType<?> born = mob.breeding().offspringType();
        Entity child = born == null ? null : PlatformMobs.createMob(born, level);
        if (child == null) return;

        PlatformMobs.placeAt(child, mob.getX(), mob.getY(), mob.getZ(), mob.getYRot(), 0f);
        if (child instanceof AddonEntity young) {
            young.beBorn();
            young.inherit(mob, mate);
        }
        level.addFreshEntity(child);
        // After the child's own spawn event, whose groups would otherwise overwrite what it inherits.
        Offspring offspring = Offspring.tryFrom(mob.components().live("minecraft:offspring"));
        if (offspring != null && child instanceof AddonEntity young) {
            offspring.passOn(young, mob, mate, mob.getRandom());
        }
        for (int i = 0; i < 7; i++) {
            level.sendParticles(ParticleTypes.HEART, mob.getRandomX(1), mob.getRandomY() + 0.5,
                mob.getRandomZ(1), 1, 0, 0, 0, 0);
        }

        // Bedrock pays for a birth out of the same component that pays for a death.
        int paid = mob.experienceWhenBred();
        if (paid > 0) {
            net.minecraft.world.entity.ExperienceOrb.award(level,
                new net.minecraft.world.phys.Vec3(mob.getX(), mob.getY(), mob.getZ()), paid);
        }
        mate = null;
    }
}
