package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.Set;

/**
 * Follows a player holding one of the items `minecraft:behavior.tempt` names.
 *
 * Java's own tempt goal reaches ten blocks in every direction, stops two and a half blocks short
 * and is never startled; Bedrock states the reach, whether height counts towards it, where to stop
 * and whether a sudden move scares the entity off, so the walk is its own here. Being startled is
 * Java's rule for it: the player moving or turning while within six blocks.
 *
 * `tempt_sound` is made as the entity is tempted and again every `sound_interval` seconds while it
 * stays tempted. Mojang's documentation counts that interval in ticks, but its strider waits 2 to 5,
 * which would be a sound several times a second, so it is read in seconds like every other sound
 * interval Bedrock states.
 */
final class TemptedGoal extends Goal {
    /** How close a player has to be for moving to startle the entity, which is Java's own six. */
    private static final double STARTLE_RANGE = 6;

    /** How long a startled or disappointed entity waits before it can be tempted again, Java's five seconds. */
    private static final int CALM_DOWN_TICKS = 100;

    /** The reach a `within_radius` of nothing or less gets in the Bedrock client. */
    private static final double DEFAULT_REACH = 16;

    private final AddonEntity mob;
    private final double speed;
    private final Set<String> items;
    private final double reach;
    private final boolean vertical;
    private final double stopDistance;
    private final boolean scares;
    private final boolean whileRidden;
    private final String startEvent;
    private final String endEvent;
    /** Whether the entity steers straight at the player rather than following a path. */
    private final boolean pointToPoint;
    private final String sound;
    private final Goals.Span soundGap;
    private int nextSoundAt;
    private Player player;
    private double seenX;
    private double seenY;
    private double seenZ;
    private float seenPitch;
    private float seenYaw;
    private int calmUntil;

    TemptedGoal(AddonEntity mob, JsonObject goal) {
        this(mob, goal, false);
    }

    private TemptedGoal(AddonEntity mob, JsonObject goal, boolean pointToPoint) {
        this.mob = mob;
        this.pointToPoint = pointToPoint;
        this.items = tempting(goal);
        this.speed = Json.number(goal, "speed_multiplier", 1);
        double stated = Json.number(goal, "within_radius", 0);
        this.reach = stated > 0 ? stated : DEFAULT_REACH;
        this.vertical = Goals.flag(goal, "can_tempt_vertically", false);
        double stop = Json.number(goal, "stop_distance", 1.5);
        this.stopDistance = stop < 0 ? 1.5 : stop;
        this.scares = Goals.flag(goal, "can_get_scared", false);
        this.whileRidden = Goals.flag(goal, "can_tempt_while_ridden", false);
        this.startEvent = Goals.event(goal, "on_tempt_start");
        this.endEvent = Goals.event(goal, "on_tempt_end");
        this.sound = Goals.text(goal, "tempt_sound");
        this.soundGap = Goals.span(goal, "sound_interval", 0, 0);
        setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    /**
     * `minecraft:behavior.float_tempt`, which Bedrock describes as point to point movement for a
     * floating entity. It steers at a random point between itself and the player's eyes, which is
     * how Java's own happy ghast follows a snowball.
     */
    static TemptedGoal floating(AddonEntity mob, JsonObject goal) {
        return new TemptedGoal(mob, goal, true);
    }

    /** What the goal says tempts this entity, by item id. */
    private static Set<String> tempting(JsonObject goal) {
        Set<String> items = new java.util.LinkedHashSet<>();
        for (com.google.gson.JsonElement item : Json.list(goal, "items")) {
            if (item.isJsonPrimitive()) {
                items.add(item.getAsString());
            } else if (item.isJsonObject()) {
                String named = Json.text(item.getAsJsonObject(), "item", null);
                if (named != null) items.add(named);
            }
        }
        return items;
    }

    @Override
    public boolean canUse() {
        if (mob.tickCount < calmUntil) return false;
        if (!whileRidden && mob.isVehicle()) return false;

        player = nearestTempting();
        return player != null;
    }

    /**
     * The nearest player holding something the entity wants, within the reach.
     *
     * Without `can_tempt_vertically` only the distance across counts, so a player on a ledge above
     * tempts the entity as readily as one beside it.
     */
    private Player nearestTempting() {
        return mob.level().players().stream()
            .filter(candidate -> candidate.isAlive() && !candidate.isSpectator())
            .filter(candidate -> tempts(candidate.getMainHandItem()) || tempts(candidate.getOffhandItem()))
            .filter(candidate -> within(candidate) <= reach)
            .min(Comparator.comparingDouble(this::within))
            .orElse(null);
    }

    private boolean tempts(net.minecraft.world.item.ItemStack stack) {
        net.minecraft.world.item.Item held = stack.getItem();
        return items.stream().anyMatch(name -> at.ioexception.mcaddon.registry.AddonItems.named(name) == held);
    }

    private double within(Player candidate) {
        double dx = candidate.getX() - mob.getX();
        double dz = candidate.getZ() - mob.getZ();
        double dy = vertical ? candidate.getY() - mob.getY() : 0;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    @Override
    public boolean canContinueToUse() {
        if (scares && player != null && startled()) return false;
        Player still = player;
        return canUse() && player == still;
    }

    private boolean startled() {
        if (mob.distanceTo(player) < STARTLE_RANGE) {
            if (player.distanceToSqr(seenX, seenY, seenZ) > 0.01) return true;
            if (Math.abs(player.getXRot() - seenPitch) > 5 || Math.abs(player.getYRot() - seenYaw) > 5) return true;
        } else {
            remember();
        }
        seenPitch = player.getXRot();
        seenYaw = player.getYRot();
        return false;
    }

    private void remember() {
        seenX = player.getX();
        seenY = player.getY();
        seenZ = player.getZ();
    }

    @Override
    public void start() {
        remember();
        seenPitch = player.getXRot();
        seenYaw = player.getYRot();
        if (startEvent != null) mob.raiseEvent(startEvent);
        nextSoundAt = mob.tickCount;
    }

    @Override
    public void stop() {
        player = null;
        halt();
        calmUntil = mob.tickCount + CALM_DOWN_TICKS;
        if (endEvent != null) mob.raiseEvent(endEvent);
    }

    /** Steering point to point gives the move control somewhere to go each tick, or it stops. */
    @Override
    public boolean requiresUpdateEveryTick() {
        return pointToPoint;
    }

    @Override
    public void tick() {
        mob.getLookControl().setLookAt(player, mob.getMaxHeadYRot() + 20, mob.getMaxHeadXRot());
        if (sound != null && mob.tickCount >= nextSoundAt) {
            mob.makeNoise(sound);
            nextSoundAt = mob.tickCount + Math.max(1, soundGap.roll(mob.getRandom()));
        }
        if (mob.distanceTo(player) < stopDistance) {
            halt();
        } else if (pointToPoint) {
            var towards = player.getEyePosition().subtract(mob.position()).scale(mob.getRandom().nextDouble())
                .add(mob.position());
            mob.getMoveControl().setWantedPosition(towards.x, towards.y, towards.z, speed);
        } else {
            mob.getNavigation().moveTo(player, speed);
        }
    }

    private void halt() {
        if (pointToPoint) {
            mob.getMoveControl().setWait();
        } else {
            mob.getNavigation().stop();
        }
    }
}
