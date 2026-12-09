package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/**
 * What every Bedrock melee goal states beside its blow: how it chases, what it may hit, and what
 * follows a hit.
 *
 * Mojang's melee goals share one base definition, and its chase is Java's `MeleeAttackGoal` with
 * the numbers stated: a new path to the target every `min_path_time` up to `max_path_time` (the top
 * left out, so the defaults are Java's 4 to 10 ticks), longer past `path_inner_boundary` and again
 * past `path_outer_boundary`, longer still when no path was found, and only once the target has
 * moved a block or at one chance in twenty. The head turns at most `y_max_head_rotation` and
 * `x_max_rotation` degrees a tick towards the target. `attack_types` names the one entity type the
 * goal attacks.
 */
final class MeleeBase {
    private final double speed;
    private final boolean tracksTarget;
    private final int pathLow;
    private final int pathHigh;
    private final double innerBoundary;
    private final double outerBoundary;
    private final int innerIncrease;
    private final int outerIncrease;
    private final int failIncrease;
    private final float headTurn;
    private final float pitchTurn;
    private final double halfFieldOfView;
    private final boolean spreadsFire;
    private final boolean completePath;
    private final int stopChance;
    private final boolean once;
    private final String onAttack;
    private final String onKill;
    private final String attackTypes;
    private Vec3 pathedTo;
    private int untilPath;

    MeleeBase(JsonObject component, boolean tracksByDefault) {
        this.speed = Json.number(component, "speed_multiplier", 1);
        this.tracksTarget = Goals.flag(component, "track_target", tracksByDefault);
        this.pathLow = Goals.ticks(component, "min_path_time", 0.2);
        this.pathHigh = Goals.ticks(component, "max_path_time", 0.55);
        this.innerBoundary = Json.number(component, "path_inner_boundary", 16);
        this.outerBoundary = Json.number(component, "path_outer_boundary", 32);
        this.innerIncrease = Goals.ticks(component, "inner_boundary_time_increase", 0.25);
        this.outerIncrease = Goals.ticks(component, "outer_boundary_time_increase", 0.5);
        this.failIncrease = Goals.ticks(component, "path_fail_time_increase", 0.75);
        this.headTurn = (float) Json.number(component, "y_max_head_rotation", 30);
        this.pitchTurn = (float) Json.number(component, "x_max_rotation", 30);
        this.halfFieldOfView = Json.number(component, "melee_fov", 90) / 2;
        this.spreadsFire = Goals.flag(component, "can_spread_on_fire", false);
        this.completePath = Goals.flag(component, "require_complete_path", false);
        this.stopChance = (int) Json.number(component, "random_stop_interval", 0);
        this.once = Goals.flag(component, "attack_once", false);
        this.onAttack = Goals.event(component, "on_attack");
        this.onKill = Goals.event(component, "on_kill");
        String types = Goals.text(component, "attack_types");
        this.attackTypes = types == null || types.isBlank() ? null : types;
    }

    double speed() {
        return speed;
    }

    boolean tracksTarget() {
        return tracksTarget;
    }

    boolean once() {
        return once;
    }

    /** Whether the goal may start against this target: its type, and a whole path where one is asked for. */
    boolean starts(Mob walker, LivingEntity target) {
        if (!attacks(target)) return false;
        if (!completePath) return true;

        Path path = walker.getNavigation().createPath(target, 0);
        return path != null && path.canReach();
    }

    /** Whether `attack_types` lets the goal go after this target. */
    boolean attacks(LivingEntity target) {
        if (attackTypes == null) return true;

        EntityType<?> named = AddonEntities.typeOf(attackTypes);
        return named != null && target.getType() == named;
    }

    /** The one in `random_stop_interval` chance, asked each time the goal is asked to go on. */
    boolean stopsAtRandom(Mob mob) {
        return stopChance > 0 && mob.getRandom().nextInt(stopChance) == 0;
    }

    boolean faces(Mob mob, LivingEntity target) {
        return Goals.sees(mob, target, halfFieldOfView);
    }

    /** Forgets the last path, so the first tick of a new run plans one. */
    void restart() {
        pathedTo = null;
        untilPath = 0;
    }

    void look(Mob looker, LivingEntity target) {
        looker.getLookControl().setLookAt(target, headTurn, pitchTurn);
    }

    /** Turns the head towards the target and, when the wait is up, plans the walker a new way there. */
    void chase(Mob looker, Mob walker, LivingEntity target) {
        look(looker, target);
        untilPath = Math.max(untilPath - 1, 0);
        if (untilPath > 0 || !tracksTarget && !looker.getSensing().hasLineOfSight(target)) return;
        if (pathedTo != null && target.distanceToSqr(pathedTo) < 1 && looker.getRandom().nextFloat() >= REPATH_CHANCE) {
            return;
        }

        pathedTo = target.position();
        untilPath = pathLow + looker.getRandom().nextInt(Math.max(1, pathHigh - pathLow));
        double away = walker.distanceToSqr(target);
        if (away > outerBoundary * outerBoundary) {
            untilPath += outerIncrease;
        } else if (away > innerBoundary * innerBoundary) {
            untilPath += innerIncrease;
        }
        if (!walker.getNavigation().moveTo(target, speed)) untilPath += failIncrease;
    }

    /** Java's chance of planning again at a target that has not moved. */
    private static final float REPATH_CHANCE = 0.05f;

    /** What a hit sets off: fire passed on from a burning bare hand, and the two events. */
    void landed(AddonEntity attacker, LivingEntity target) {
        if (spreadsFire && attacker.isOnFire() && attacker.getMainHandItem().isEmpty()) {
            // Java's burning zombie passes on two seconds of fire for each step of the difficulty.
            target.setRemainingFireTicks(Math.max(target.getRemainingFireTicks(),
                2 * attacker.level().getDifficulty().getId() * Goals.TICKS_PER_SECOND));
        }
        if (onAttack != null) EntityEvents.trigger(attacker, onAttack, target, ServerHooks.state());
        if (onKill != null && !target.isAlive()) {
            EntityEvents.trigger(attacker, onKill, target, ServerHooks.state());
        }
    }
}
