package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;

/**
 * Closes on the target and hits it, at the reach and the pace the pack's melee behaviour states.
 *
 * Bedrock's four melee behaviours chase the same way, which `MeleeBase` answers with what they
 * share. What they state about the blow itself is answered here: the wait between blows and the
 * reach. `melee_box_attack` reaches as far as its own box grown sideways by `horizontal_reach`; the
 * others reach `reach_multiplier` times their width, which is the distance Java's own goal used
 * before it turned to boxes. `delayed_attack` swings for `attack_duration` seconds, which is also
 * its wait between blows, makes its `sound_event` as the swing starts and lands the blow
 * `hit_delay_pct` of the way through. `stomp_attack` hurts only a target within
 * `stomp_range_multiplier` times its width, and a stomp that falls short within
 * `no_damage_range_multiplier` times that range still costs it its wait.
 */
public final class MeleeGoal extends MeleeAttackGoal {
    /** Which of Bedrock's melee behaviours this is, which decides how the blow lands. */
    public enum Kind { PLAIN, BOX, DELAYED, STOMP }

    private final AddonEntity attacker;
    private final MeleeBase base;
    private final Kind kind;
    private final int cooldown;
    private final int hitDelay;
    private final double stompMultiplier;
    private final double missMultiplier;
    private final String swingSound;
    private LivingEntity pending;
    private int pendingAt;
    private final Double boxReach;
    private final double reachMultiplier;
    private int readyAt;
    private boolean spent;

    public MeleeGoal(AddonEntity attacker, JsonObject component, Kind kind, MeleeBase base) {
        super(attacker, base.speed(), base.tracksTarget());
        this.attacker = attacker;
        this.base = base;
        this.kind = kind;
        this.cooldown = kind == Kind.DELAYED ? Goals.ticks(component, "attack_duration", 0.75)
            : Goals.ticks(component, "cooldown_time", 1);
        this.hitDelay = kind == Kind.DELAYED
            ? (int) Math.round(cooldown * Json.number(component, "hit_delay_pct", 0.5)) : 0;
        this.swingSound = kind == Kind.DELAYED ? Json.text(component, "sound_event", "attack.strong") : null;
        this.stompMultiplier = Json.number(component, "stomp_range_multiplier", 2);
        this.missMultiplier = Json.number(component, "no_damage_range_multiplier", 2);
        this.boxReach = kind == Kind.BOX ? Json.number(component, "horizontal_reach", DEFAULT_BOX_REACH) : null;
        this.reachMultiplier = Json.number(component, "reach_multiplier", 2);
    }

    /** Bedrock's default sideways growth of the attacker's box, as its schema states it. */
    private static final double DEFAULT_BOX_REACH = 0.8;

    @Override
    public boolean canUse() {
        return !spent && super.canUse() && base.starts(attacker, attacker.getTarget());
    }

    @Override
    public boolean canContinueToUse() {
        if (spent || base.stopsAtRandom(attacker)) return false;
        return super.canContinueToUse() && base.attacks(attacker.getTarget());
    }

    @Override
    public void start() {
        super.start();
        base.restart();
    }

    /** Java's chase with the pack's timings and turns, then the blow, which is answered here. */
    @Override
    public void tick() {
        LivingEntity target = attacker.getTarget();
        if (target == null) return;

        base.chase(attacker, attacker, target);
        checkAndPerformAttack(target);
        if (pending == null || attacker.tickCount < pendingAt) return;

        LivingEntity struck = pending;
        pending = null;
        if (struck.isAlive() && inReach(struck)) land(struck);
    }

    @Override
    public void stop() {
        super.stop();
        pending = null;
    }

    //? if >=1.21 {
    @Override
    protected void checkAndPerformAttack(LivingEntity target) {
    //?} else {
    /*@Override
    protected void checkAndPerformAttack(LivingEntity target, double distanceSqr) {
    *///?}
        if (attacker.tickCount < readyAt || !inReach(target) || !base.faces(attacker, target)
            || !attacker.getSensing().hasLineOfSight(target)) {
            return;
        }
        double stomp = attacker.getBbWidth() * stompMultiplier;
        double away = attacker.distanceTo(target);
        if (kind == Kind.STOMP && away > stomp * missMultiplier) return;

        readyAt = attacker.tickCount + cooldown;
        PlatformMobs.swing(attacker, InteractionHand.MAIN_HAND, true);
        attacker.makeNoise(swingSound);
        if (kind == Kind.STOMP && away > stomp) return;
        if (hitDelay > 0) {
            pending = target;
            pendingAt = attacker.tickCount + hitDelay;
            return;
        }
        land(target);
    }

    private void land(LivingEntity target) {
        //? if >=26 {
        boolean hit = attacker.doHurtTarget(getServerLevel(attacker), target);
        //?} else {
        /*boolean hit = attacker.doHurtTarget(target);
        *///?}
        if (!hit) return;

        spent = base.once();
        base.landed(attacker, target);
    }

    private boolean inReach(LivingEntity target) {
        if (boxReach != null) {
            return attacker.getBoundingBox().inflate(boxReach, 0, boxReach).intersects(target.getBoundingBox());
        }
        return reaches(attacker, target, reachMultiplier);
    }

    /** Whether `target` is within `multiplier` times the attacker's width, the reach of Java's old goal. */
    static boolean reaches(net.minecraft.world.entity.Mob attacker, LivingEntity target, double multiplier) {
        double reach = attacker.getBbWidth() * multiplier;
        return attacker.distanceToSqr(target) <= reach * reach + target.getBbWidth();
    }

}
