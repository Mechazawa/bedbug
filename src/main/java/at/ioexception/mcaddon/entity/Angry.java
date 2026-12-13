package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockUnits;
import at.ioexception.mcaddon.bedrock.behaviour.Families;
import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import at.ioexception.mcaddon.state.AddonState;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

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
        JsonObject angry = owner.components().live("minecraft:angry");
        if (angry == null) return;
        if (spreads()) broadcast(owner.getTarget());

        String sound = Goals.text(angry, "angry_sound");
        if (sound == null || owner.tickCount < nextSoundAt) return;

        owner.makeNoise(sound);
        JsonObject interval = angry.has("sound_interval") && angry.get("sound_interval").isJsonObject()
            ? angry.getAsJsonObject("sound_interval") : null;
        double low = Json.number(interval, "range_min", 0);
        double high = Math.max(low, Json.number(interval, "range_max", 0));
        nextSoundAt = owner.tickCount + (int) ((low + owner.getRandom().nextDouble() * (high - low))
            * BedrockUnits.TICKS_PER_SECOND);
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
        AddonState state = ServerHooks.state();
        if (state == null) return;

        JsonObject angry = owner.components().live("minecraft:angry");
        if (angry == null) {
            calmAtTick = -1;
            return;
        }

        if (calmAtTick < 0) {
            double seconds = Json.number(angry, "duration", 25);
            double spread = Json.number(angry, "duration_delta", 0);
            calmAtTick = owner.tickCount + BedrockUnits.ticks(seconds
                + (spread > 0 ? ThreadLocalRandom.current().nextDouble(-spread, spread) : 0));
            return;
        }
        if (owner.tickCount < calmAtTick) return;

        calmAtTick = -1;
        String event = Goals.event(angry, "calm_event");
        if (event != null) EntityEvents.trigger(owner, event, null, state);
    }

    /** Spreads the anger to what the entity struck, where `broadcast_anger_on_attack` says so. */
    final void struck(LivingEntity struck) {
        if (owner.components().flag("minecraft:angry", "broadcast_anger_on_attack", false)) broadcast(struck);
    }

    /** Spreads the anger to whoever hurt the entity, where `broadcast_anger_on_being_attacked` says so. */
    final void hurtBy(LivingEntity attacker) {
        if (owner.components().flag("minecraft:angry", "broadcast_anger_on_being_attacked", false)) {
            broadcast(attacker);
        }
    }

    /**
     * Spreads the anger to whoever killed the entity. `broadcast_anger_when_dying` is yes unless the
     * pack says otherwise, for a mob that spreads its anger at all.
     */
    final void killedBy(Entity killer) {
        if (spreads() && owner.components().flag("minecraft:angry", "broadcast_anger_when_dying", true)
            && killer instanceof LivingEntity living) {
            broadcast(living);
        }
    }

    /**
     * Whether the entity may pick a fight with the target. `filters` on `minecraft:angry` names who
     * the entity leaves alone while angry, which is how a piglin in a rage still spares the other
     * piglins.
     */
    final boolean spares(LivingEntity target) {
        JsonObject angry = owner.components().live("minecraft:angry");
        return angry != null && angry.has("filters") && !Goals.filter(angry, "filters")
            .matches(new Filter.Context(owner, target, target, ServerHooks.state()));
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
    private void broadcast(LivingEntity quarry) {
        JsonObject angry = owner.components().live("minecraft:angry");
        if (angry == null || quarry == null || !quarry.isAlive()) return;

        double range = Json.number(angry, "broadcast_range", Json.number(angry, "broadcastRange", 20));
        Set<String> families = new HashSet<>();
        Json.list(angry, "broadcast_targets").stream()
            .filter(JsonElement::isJsonPrimitive)
            .forEach(family -> families.add(family.getAsString()));
        Filter allowed = Goals.filter(angry, "broadcast_filters");

        owner.level().getEntitiesOfClass(Mob.class, owner.getBoundingBox().inflate(range),
                other -> other != owner && other != quarry && other.getTarget() == null
                    && (families.isEmpty() ? other.getType() == owner.getType()
                        : !Collections.disjoint(Families.of(other), families))
                    && allowed.matches(new Filter.Context(owner, other, other, ServerHooks.state())))
            .forEach(other -> other.setTarget(quarry));
    }

    /** Whether `minecraft:angry` is live and says its anger spreads, in either spelling of the flag. */
    private boolean spreads() {
        JsonObject angry = owner.components().live("minecraft:angry");
        return Goals.flag(angry, "broadcast_anger", Goals.flag(angry, "broadcastAnger", false));
    }
}
