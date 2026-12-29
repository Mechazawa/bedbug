package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.platform.PlatformMobs;
import com.google.gson.JsonObject;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;

/**
 * `minecraft:memory_behavior.melee_attack`: hits the entity's target once it is in reach, and never
 * walks towards it.
 *
 * Mojang states only a priority and the controls. The goal leaves the getting there to the goals
 * that move the entity, as every `minecraft:memory_behavior.*` is one step of what an entity does,
 * and the blow is `minecraft:behavior.melee_attack` with every field at its default: a reach of twice
 * the attacker's width, one blow a second, and only at a target in sight inside a field of view of
 * 90 degrees.
 */
final class MemoryMeleeGoal extends Goal {
    private static final double REACH_MULTIPLIER = 2;

    private static final int COOLDOWN = Goals.TICKS_PER_SECOND;

    private final AddonEntity attacker;
    private final MeleeBase base;
    private int readyAt;

    MemoryMeleeGoal(AddonEntity attacker, JsonObject component) {
        this.attacker = attacker;
        this.base = new MeleeBase(component, false);
        setFlags(Goals.controls(component));
    }

    @Override
    public boolean canUse() {
        LivingEntity target = attacker.getTarget();
        return target != null && target.isAlive() && MeleeGoal.reaches(attacker, target, REACH_MULTIPLIER);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        LivingEntity target = attacker.getTarget();
        if (target == null) return;

        base.look(attacker, target);
        if (attacker.tickCount < readyAt || !base.faces(attacker, target)
            || !attacker.getSensing().hasLineOfSight(target)) {
            return;
        }

        readyAt = attacker.tickCount + COOLDOWN;
        PlatformMobs.swing(attacker, InteractionHand.MAIN_HAND, true);
        //? if >=26 {
        boolean hit = attacker.doHurtTarget(getServerLevel(attacker), target);
        //?} else {
        /*boolean hit = attacker.doHurtTarget(target);
        *///?}
        if (hit) base.landed(attacker, target);
    }
}
