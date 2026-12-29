package at.ioexception.mcaddon.entity;

import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * The movement components that change how an add-on entity moves each tick: its body's turn, a
 * bounce, a speed per medium, air drag, ground friction, a balloon's lift, a square facing and a
 * flock.
 */
final class Motion {
    /** The share of its speed Java leaves a mob moving through air along the ground plane. */
    private static final double AIR_DRAG = 0.91;
    /** How much of its speed an entity loses per tick for each point of friction above one. */
    private static final double FRICTION_PER_STEP = 0.2;
    /** The one friction every block had before a block carried its own, which grass still has. */
    private static final float LEGACY_FRICTION = 0.6f;
    /** How hard a balloon of mass one pulls upwards in one tick. */
    private static final double BALLOON_LIFT = 0.05;

    private final AddonEntity mob;
    /** Whether the entity keeps out of flocks, rolled the first time it flocked. */
    private Boolean loner;

    Motion(AddonEntity mob) {
        this.mob = mob;
    }

    /** Applies, in turn, the components that move the entity every tick. */
    final void tick() {
        holdBody();
        bounce();
        swimAtItsOwnSpeed();
        dragThroughAir();
        rubAlongTheGround();
        slideTheOldWay();
        floatUpwards();
    }

    /**
     * Keeps the entity's body where the pack said it should be.
     *
     * `minecraft:body_rotation_blocked` is a body that never turns and
     * `minecraft:body_rotation_always_follows_head` is one that turns with every glance, which are
     * the two ends of what Java otherwise eases between.
     */
    private void holdBody() {
        if (mob.components().has("minecraft:body_rotation_blocked")) {
            mob.setYBodyRot(mob.yBodyRotO);
        } else if (mob.components().has("minecraft:body_rotation_always_follows_head")) {
            mob.setYBodyRot(mob.getYHeadRot());
        }
    }

    /** Throws the entity back up off the ground by as much as `minecraft:bounciness` asks. */
    private void bounce() {
        if (!mob.components().has("minecraft:bounciness") || !mob.onGround()) return;

        double fell = -mob.getDeltaMovement().y;
        if (fell <= 0.1) return;

        double kept = mob.components().number("minecraft:bounciness", "bounciness_value", 0.9);
        mob.setDeltaMovement(mob.getDeltaMovement().x, fell * kept, mob.getDeltaMovement().z);
        mob.fallDistance = 0;
    }

    /**
     * Moves the entity at the speed the pack said its medium allows.
     *
     * Bedrock states a speed per medium as its own component and Java has one movement speed, so the
     * attribute is moved as the entity enters and leaves, and put back on land.
     */
    private void swimAtItsOwnSpeed() {
        EntityComponents components = mob.components();
        if (!components.has("minecraft:lava_movement") && !components.has("minecraft:underwater_movement")
            && !components.has("minecraft:water_movement")) {
            return;
        }

        String component = null;
        if (mob.isInLava() && components.has("minecraft:lava_movement")) {
            component = "minecraft:lava_movement";
        } else if (mob.isInWater() && components.has("minecraft:underwater_movement")) {
            component = "minecraft:underwater_movement";
        } else if (mob.isInWater() && components.has("minecraft:water_movement")) {
            component = "minecraft:water_movement";
        }

        AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;

        double onLand = components.number("minecraft:movement", "value", mob.definition().movementSpeed());
        double wanted = component == null ? onLand : components.number(component, "value", onLand);
        if (speed.getBaseValue() != wanted) speed.setBaseValue(wanted);
    }

    /**
     * `minecraft:air_drag_modifier` is how quickly the entity loses the speed it left the ground with.
     *
     * `minecraft:uses_uniform_air_drag` asks for that same drag on the rise and the fall. Java drags
     * a mob along the ground plane and leaves the vertical to gravity alone, so the share it leaves
     * a mob going sideways is applied upwards too.
     */
    private void dragThroughAir() {
        boolean uniform = mob.components().has("minecraft:uses_uniform_air_drag");
        if (!mob.components().has("minecraft:air_drag_modifier") && !uniform) return;
        if (mob.onGround()) return;

        double kept = mob.components().number("minecraft:air_drag_modifier", "value", 1);
        mob.setDeltaMovement(mob.getDeltaMovement().multiply(kept, uniform ? kept * AIR_DRAG : 1, kept));
    }

    /**
     * `minecraft:friction_modifier` is how much of the ground's grip this entity feels.
     *
     * Java takes friction from the block rather than from whatever is standing on it, so what the
     * modifier changes here is the speed the entity keeps between two ticks: above one it stops
     * sooner than the ground alone would stop it, and below one it slides further.
     */
    private void rubAlongTheGround() {
        if (!mob.components().has("minecraft:friction_modifier") || !mob.onGround()) return;

        double modifier = mob.components().number("minecraft:friction_modifier", "value", 1);
        if (modifier == 1 || modifier < 0) return;

        double kept = Math.max(0, Math.min(1, 1 - (modifier - 1) * FRICTION_PER_STEP));
        mob.setDeltaMovement(mob.getDeltaMovement().multiply(kept, 1, kept));
    }

    /**
     * `minecraft:uses_legacy_friction` takes the ground's own grip out of how the entity slows down.
     *
     * Java slows a mob by the friction of the block under it, so ice carries it further than grass
     * does. An entity on Bedrock's older rules feels the same friction wherever it stands, which is
     * put back by correcting each step by the difference between the two.
     */
    private void slideTheOldWay() {
        if (!mob.components().has("minecraft:uses_legacy_friction") || !mob.onGround()) return;

        float ground = mob.level().getBlockState(mob.blockPosition().below()).getBlock().getFriction();
        if (ground <= 0 || ground == LEGACY_FRICTION) return;

        double corrected = LEGACY_FRICTION / ground;
        mob.setDeltaMovement(mob.getDeltaMovement().multiply(corrected, 1, corrected));
    }

    /**
     * Rises the way `minecraft:balloon` describes, up to the height the pack allows.
     *
     * The component describes the balloon rather than what is tied to it, so what it carries is a
     * mass and a ceiling. Java has gravity and no balloon, so the mass decides how hard the lift
     * pulls against it and the ceiling is where the entity stops climbing.
     */
    private void floatUpwards() {
        if (!mob.components().has("minecraft:balloon")) return;

        double ceiling = mob.components().number("minecraft:balloon", "max_height", 0);
        if (ceiling > 0 && mob.getY() >= ceiling) {
            mob.setDeltaMovement(mob.getDeltaMovement().x, 0, mob.getDeltaMovement().z);
            return;
        }

        double mass = Math.max(0.01, mob.components().number("minecraft:balloon", "mass", 1));
        mob.setDeltaMovement(mob.getDeltaMovement().add(0, BALLOON_LIFT / mass, 0));
        mob.fallDistance = 0;
    }

    /** `minecraft:rotation_axis_aligned` keeps the entity square to the world rather than turning freely. */
    final void faceTheGrid() {
        if (!mob.components().has("minecraft:rotation_axis_aligned")) return;

        float square = Math.round(mob.getYRot() / 90f) * 90f;
        mob.setYRot(square);
        mob.setYBodyRot(square);
        mob.setYHeadRot(square);
    }

    /**
     * `minecraft:flocking` steers the entity among the others of its kind around it, unless the
     * entity rolled `loner_chance` the first time it flocked and keeps to itself.
     */
    final void flock() {
        Flocking flocking = Flocking.tryFrom(mob.components().live("minecraft:flocking"));
        if (flocking == null) return;

        if (loner == null) loner = flocking.rollsLoner(mob.getRandom());
        if (!loner) mob.setDeltaMovement(mob.getDeltaMovement().add(flocking.steer(mob)));
    }
}
