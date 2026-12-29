package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.bedrock.behaviour.ServerEntityDefinition;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * The lead on an add-on entity and the leads tied to it: `minecraft:leashable`, its presets and
 * events, and `minecraft:leashable_to`.
 */
final class Leash {
    /** Past the distance at which Java snaps a lead on any supported version. */
    private static final double LEASH_REACH = 16;

    private final AddonEntity mob;
    private JsonObject heldLeashable;
    private JsonObject heldLeashableTo;
    private boolean wasLeashed;

    Leash(AddonEntity mob) {
        this.mob = mob;
    }

    /**
     * Lets go of the leads a group took with it, which `unleash_on_removal` asks for by default.
     *
     * `minecraft:leashable` going takes the lead off this entity, and `minecraft:leashable_to` going
     * frees whatever was tied to it. Each is compared with what the entity carried before the groups
     * changed, so an entity read back from storage lets go of nothing.
     */
    final void releaseWhatAGroupTook() {
        JsonObject leashable = mob.components().live("minecraft:leashable");
        if (leashable == null && releases(heldLeashable) && mob.isLeashed()) PlatformMobs.unleash(mob);
        heldLeashable = leashable;

        JsonObject leashableTo = mob.components().live("minecraft:leashable_to");
        if (leashableTo == null && releases(heldLeashableTo)) {
            mob.level().getEntities(mob, mob.getBoundingBox().inflate(LEASH_REACH),
                other -> PlatformMobs.leashHolder(other) == mob).forEach(PlatformMobs::unleash);
        }
        heldLeashableTo = leashableTo;
    }

    private static boolean releases(JsonObject held) {
        return held != null && Json.flag(held, "unleash_on_removal", true);
    }

    /**
     * Fires the events a pack wrote for a lead going on and coming off.
     *
     * Bedrock writes each as a trigger, which is the bare event name or the object carrying it, and
     * a reader taking only one of the two forms finds nothing in Mojang's own entities.
     */
    final void notice() {
        boolean leashed = mob.isLeashed();
        if (leashed == wasLeashed) return;
        wasLeashed = leashed;

        JsonObject body = mob.components().live("minecraft:leashable");
        String event = leashed
            ? ServerEntityDefinition.event(body, "on_leash")
            : ServerEntityDefinition.event(body, "on_unleash");
        if (event != null) EntityEvents.trigger(mob, event, null);
    }

    /**
     * The preset of `minecraft:leashable` that applies to the entity holding the lead, which is the
     * first whose `filter` holds with the holder as `other`; an empty one where none does.
     *
     * Its distances are blocks: the lead pulls past `hard_distance`, which Bedrock defaults to seven,
     * and breaks past `max_distance`, which it defaults to the twelve Java breaks at as well.
     */
    private JsonObject preset() {
        Entity holder = PlatformMobs.leashHolder(mob);
        return mob.components().list("minecraft:leashable", "presets").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .filter(preset -> holder == null
                ? !preset.has("filter")
                : Goals.filter(preset, "filter").matches(new Filter.Context(mob, holder, holder)))
            .findFirst()
            .orElseGet(JsonObject::new);
    }

    final double snapDistance() {
        return Json.number(preset(), "max_distance", 12);
    }

    final double elasticDistance() {
        return Json.number(preset(), "hard_distance", 7);
    }

    /** `quad_dampened` is four springs, one at each side, which is Java's quad lead. */
    final boolean quad() {
        return "quad_dampened".equals(Json.text(preset(), "spring_type", null));
    }

    /** `soft_distance` is how far off the holder the entity starts walking back towards it. */
    final boolean walksBackTo(Entity holder) {
        return mob.distanceTo(holder) > Json.number(preset(), "soft_distance", 4);
    }

    /**
     * Whether a player taking the lead off whatever else holds this entity is refused.
     *
     * `can_be_stolen` is Bedrock's answer, and it defaults to yes. From 26 Java lets a player with a
     * lead take a mob off a post or another mob, so a pack saying no refuses that player; before 26
     * Java lets nobody take a mob that is already tied, which is the answer a pack saying no wants.
     */
    final boolean stolenBy(Entity holder) {
        boolean stealing = holder instanceof Player && mob.isLeashed() && PlatformMobs.leashHolder(mob) != holder;
        return stealing && !mob.components().flag("minecraft:leashable", "can_be_stolen", true);
    }
}
