package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.Families;
import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerSession;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

import java.util.Collections;
import java.util.Set;

/**
 * What `minecraft:angry` does while a group holds it on an add-on entity: how long the anger lasts,
 * the sound it makes, who it spares and how it spreads to others.
 *
 * `minecraft:anger_level` is a count of provocations and lives in {@link Anger}.
 */
public final class Angry {
    private final AddonEntity owner;
    private int nextSoundAt;
    private int calmAtTick = -1;

    Angry(AddonEntity owner) {
        this.owner = owner;
    }

    /**
     * Tells everything reading the entity whether the group holding `minecraft:angry` is on.
     *
     * Bedrock has no other place for it: all twenty vanilla uses are inside a group and none is at
     * the top, because being angry is a state something put the entity into. A pack branches on
     * `query.is_angry` in its render controllers and its filters, so the flag is published from the
     * live set the same way a marker is, and goes false again when the group leaves.
     */
    final void publish() {
        if (owner.definition() == null) return;

        if (owner.components().mentions("minecraft:angry")) {
            owner.setValue("is_angry", owner.components().has("minecraft:angry"));
        }
    }

    /**
     * While angry and broadcasting, the quarry is handed on, and `angry_sound` is made again after
     * each wait `sound_interval` spans.
     */
    final void tick() {
        AngryComponent angry = AngryComponent.tryFrom(owner.components());
        if (angry == null) return;
        if (angry.broadcastAnger()) broadcast(angry, owner.getTarget());
        if (angry.angrySound() == null || owner.tickCount < nextSoundAt) return;

        owner.makeNoise(angry.angrySound());
        nextSoundAt = owner.tickCount + angry.soundWait(owner.getRandom());
    }

    /**
     * `minecraft:angry` keeps the entity angry for the time it names and then calms it down again.
     *
     * The event a pack names is what removes the group, so the count has to end even for an entity
     * nothing provokes again: without it a bee stung once stays angry for as long as it lives.
     * `duration_delta` spreads the calm over a crowd so a swarm does not settle on the same tick.
     * Asked on the sensors' interval.
     */
    final void calmDown() {
        if (ServerSession.of(owner).state() == null) return;

        AngryComponent angry = AngryComponent.tryFrom(owner.components());
        if (angry == null) {
            calmAtTick = -1;
            return;
        }

        if (calmAtTick < 0) {
            calmAtTick = owner.tickCount + angry.calmWait();
            return;
        }
        if (owner.tickCount < calmAtTick) return;

        calmAtTick = -1;
        if (angry.calmEvent() != null) EntityEvents.trigger(owner, angry.calmEvent(), null);
    }

    /** Spreads the anger to what the entity struck, where `broadcast_anger_on_attack` says so. */
    final void struck(LivingEntity struck) {
        AngryComponent angry = AngryComponent.tryFrom(owner.components());
        if (angry != null && angry.broadcastAngerOnAttack()) broadcast(angry, struck);
    }

    /** Spreads the anger to whoever hurt the entity, where `broadcast_anger_on_being_attacked` says so. */
    final void hurtBy(LivingEntity attacker) {
        AngryComponent angry = AngryComponent.tryFrom(owner.components());
        if (angry != null && angry.broadcastAngerOnBeingAttacked()) broadcast(angry, attacker);
    }

    /**
     * Spreads the anger to whoever killed the entity. `broadcast_anger_when_dying` is yes unless the
     * pack says otherwise, for a mob that spreads its anger at all.
     */
    final void killedBy(Entity killer) {
        AngryComponent angry = AngryComponent.tryFrom(owner.components());
        if (angry != null && angry.broadcastAnger() && angry.broadcastAngerWhenDying()
            && killer instanceof LivingEntity living) {
            broadcast(angry, living);
        }
    }

    /**
     * Whether the entity may pick a fight with the target. `filters` on `minecraft:angry` names who
     * the entity leaves alone while angry, which is how a piglin in a rage still spares the other
     * piglins.
     */
    final boolean spares(LivingEntity target) {
        AngryComponent angry = AngryComponent.tryFrom(owner.components());
        return angry != null && angry.spared() != null
            && !angry.spared().matches(new Filter.Context(owner, target, target));
    }

    /**
     * Hands the entity's quarry to the others `minecraft:angry` names, which is how Bedrock spreads
     * anger: each of them takes the quarry as its own target, and its own `on_target_acquired` is
     * what makes it angry in turn, the way a wolf pack turns on whoever hurt one of them.
     *
     * The others are the same definition within `broadcast_range` blocks, or the families
     * `broadcast_targets` lists, and `broadcast_filters` is asked about each with this entity as
     * `self` and the one told as `other`. One already after something keeps what it is after.
     */
    private void broadcast(AngryComponent angry, LivingEntity quarry) {
        if (quarry == null || !quarry.isAlive()) return;

        Set<String> families = angry.broadcastTargets();
        owner.level().getEntitiesOfClass(Mob.class, owner.getBoundingBox().inflate(angry.broadcastRange()),
                other -> other != owner && other != quarry && other.getTarget() == null
                    && (families.isEmpty() ? other.getType() == owner.getType()
                        : !Collections.disjoint(Families.of(other), families))
                    && angry.broadcastFilters().matches(new Filter.Context(owner, other, other)))
            .forEach(other -> other.setTarget(quarry));
    }
}
