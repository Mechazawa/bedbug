package at.ioexception.mcaddon.bedrock.entity;

import at.ioexception.mcaddon.entity.Travelled;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.fox.Fox;
import net.minecraft.world.entity.animal.panda.Panda;

import java.util.Map;

/**
 * What a filter and a Molang query both ask about one entity, so the two cannot answer apart.
 *
 * The properties are the ones a behaviour pack and this mod set on the entity: the server's own on a
 * server, and the copy it sent on a client. A fact Java keeps only on the server is read there from
 * the entity and on a client from the property the server publishes for it.
 */
public record EntityFacts(Entity entity, Map<String, Object> properties) {
    /** A step shorter than this, in blocks a tick, is standing still. Mojang publishes no threshold. */
    private static final double STILL = 1.0E-3;

    /** Whether the entity went anywhere in its last tick, however it got there. */
    public boolean isMoving() {
        return ((Travelled) entity).mcaddon$lastStep().length() > STILL;
    }

    /**
     * A pack's entity and Java's camel sit in the sitting pose, and Java's tamed animals, foxes and
     * pandas keep sitting in a flag of their own.
     */
    public boolean isSitting() {
        return entity.getPose() == Pose.SITTING
            || entity instanceof TamableAnimal tamed && tamed.isInSittingPose()
            || entity instanceof Fox fox && fox.isSitting()
            || entity instanceof Panda panda && panda.isSitting();
    }

    /** In a bed, or lying down to sleep where it stands, as a pack's nap and a pet's rest do. */
    public boolean isSleeping() {
        return entity instanceof LivingEntity living
            && (living.isSleeping() || living.getPose() == Pose.SLEEPING);
    }

    /**
     * A pack's own entity is young through a component group, which only the server holds, so the
     * answer travels as a property. Java's own mobs sync their age themselves.
     */
    public boolean isBaby() {
        return flag("is_baby") || entity instanceof LivingEntity living && living.isBaby();
    }

    /** Java sends a client no target, so a client reads the flag the server publishes. */
    public boolean hasTarget() {
        return entity.level().isClientSide()
            ? flag("has_target") : entity instanceof Mob mob && mob.getTarget() != null;
    }

    /** A property read as a Molang flag: a boolean as it is, a number as true unless it is zero. */
    public boolean flag(String name) {
        Object value = properties.get(name);
        return value instanceof Boolean set ? set : value instanceof Number number && number.doubleValue() != 0;
    }
}
