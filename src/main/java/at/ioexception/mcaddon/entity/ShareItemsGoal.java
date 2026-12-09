package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.server.ServerHooks;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;

/**
 * `minecraft:behavior.share_items`: carries what the entity is holding to another of its own kind,
 * unless the pack's filter picks somebody, and puts it down in front of them.
 */
public final class ShareItemsGoal extends Goal {
    /** How hard the handover is thrown, and how much of that goes upward. */
    private static final double THROW_FORCE = 0.2;
    private static final double THROW_RISE = 1.2;

    private final AddonEntity mob;
    private final double searchRange;
    private final double reach;
    private final double speed;
    private final Filter wanted;
    private LivingEntity receiver;

    public ShareItemsGoal(AddonEntity mob, JsonObject component) {
        this.mob = mob;
        this.searchRange = Json.number(component, "max_dist", 3);
        this.reach = Json.number(component, "goal_radius", 2);
        this.speed = Json.number(component, "speed_multiplier", 1);
        this.wanted = component.has("entity_types") ? Filter.entityTypes(component.get("entity_types")) : null;
        setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (mob.getMainHandItem().isEmpty()) return false;

        receiver = nearest();
        return receiver != null;
    }

    @Override
    public boolean canContinueToUse() {
        return receiver != null && receiver.isAlive() && !mob.getMainHandItem().isEmpty();
    }

    @Override
    public void stop() {
        receiver = null;
    }

    @Override
    public void tick() {
        if (receiver == null) return;

        mob.getLookControl().setLookAt(receiver, 30f, 30f);
        if (mob.distanceTo(receiver) > reach) {
            mob.getNavigation().moveTo(receiver, speed);
            return;
        }

        mob.getNavigation().stop();
        handOver(receiver);
        receiver = null;
    }

    /** Lets go of what the entity is holding, aimed at whoever it walked to. */
    private void handOver(LivingEntity taker) {
        if (!(mob.level() instanceof ServerLevel level)) return;

        ItemStack held = mob.getMainHandItem();
        if (held.isEmpty()) return;

        mob.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        ItemEntity dropped = new ItemEntity(level, mob.getX(), mob.getEyeY(), mob.getZ(), held.copy());

        Vec3 towards = taker.position().subtract(mob.position()).normalize();
        dropped.setDeltaMovement(towards.x * THROW_FORCE,
            towards.y * THROW_FORCE + THROW_FORCE * THROW_RISE, towards.z * THROW_FORCE);
        level.addFreshEntity(dropped);
    }

    /** Whoever this hands over to: the pack's own filter decides, or failing that the entity's kind. */
    private LivingEntity nearest() {
        List<LivingEntity> nearby = mob.level().getEntitiesOfClass(LivingEntity.class,
            mob.getBoundingBox().inflate(searchRange), other -> other != mob && accepts(other));
        return nearby.stream().min(Comparator.comparingDouble(mob::distanceToSqr)).orElse(null);
    }

    private boolean accepts(LivingEntity other) {
        if (wanted != null) {
            return wanted.matches(new Filter.Context(mob, other, other, ServerHooks.state()));
        }
        return other.getType() == mob.getType();
    }
}
