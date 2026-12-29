package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.registry.AddonItems;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerSession;
import at.ioexception.mcaddon.server.WorldEvents;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * How an add-on entity comes to belong to a player, which `minecraft:tameable`, `minecraft:trusting`
 * and `minecraft:tamemount` state.
 *
 * The first two take one of their items and succeed at their `probability`, which is certain unless
 * a pack says otherwise. `minecraft:tamemount` is broken in by riding instead, so its food only raises
 * the entity's temper, and an item it rejects angers it rather than doing anything else.
 */
public final class Taming {
    private final AddonEntity owner;

    Taming(AddonEntity owner) {
        this.owner = owner;
    }

    /** Being fed one of the items that tames the entity, wins its trust or calms it for a rider. */
    final boolean feed(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) return false;

        String id = AddonItems.identifierOf(held.getItem());
        JsonObject tameable = owner.components().live("minecraft:tameable");
        if (foodOf(tameable, "tame_items", id)) {
            if (!player.getAbilities().instabuild) held.shrink(1);
            if (owner.getRandom().nextDouble() < Json.number(tameable, "probability", 1)) {
                tame(player, Goals.event(tameable, "tame_event"));
            }
            return true;
        }

        JsonObject trusting = owner.components().live("minecraft:trusting");
        if (foodOf(trusting, "trust_items", id)) {
            if (!player.getAbilities().instabuild) held.shrink(1);
            if (owner.getRandom().nextDouble() < Json.number(trusting, "probability", 1)) {
                ServerSession.stateOf(owner).setProperty(owner.getUUID(), "is_tamed", true);
                owner.setOwner(player);
                fire(Goals.event(trusting, "trust_event"));
            }
            return true;
        }
        return tempered(player, held, id);
    }

    /**
     * Food and the items a mount will not have near it, which `minecraft:tamemount` lists for an
     * entity nobody has broken in yet.
     *
     * Each of `feed_items` raises the temper by its `temper_mod`, as Java's horse food does; holding
     * one of `auto_reject_items` makes the entity mad, which a pack hears as its `mad` sound.
     */
    private boolean tempered(Player player, ItemStack held, String id) {
        JsonObject mount = owner.components().live("minecraft:tamemount");
        if (mount == null || owner.ownerUuid() != null) return false;

        if (foodOf(mount, "auto_reject_items", id)) {
            owner.makeNoise("mad");
            return true;
        }
        JsonObject food = Json.list(mount, "feed_items").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .filter(entry -> AddonEntity.names(Json.text(entry, "item", null), id))
            .findFirst()
            .orElse(null);
        if (food == null) return false;

        if (!player.getAbilities().instabuild) held.shrink(1);
        setTemper(temper() + (int) Json.number(food, "temper_mod", 0));
        return true;
    }

    /**
     * One try at breaking the entity in, made each time it bucks its rider: the entity belongs to the
     * rider once a roll below `max_temper` lands under its temper, and otherwise its temper rises by
     * `attempt_temper_mod`. Java's horse makes the same roll with the same numbers.
     */
    public boolean brokenInBy(Player rider) {
        JsonObject mount = owner.components().live("minecraft:tamemount");
        if (mount == null || owner.ownerUuid() != null) return false;

        int ceiling = (int) Json.number(mount, "max_temper", 100);
        if (ceiling > 0 && owner.getRandom().nextInt(ceiling) < temper()) {
            tame(rider, Goals.event(mount, "tame_event"));
            return true;
        }
        setTemper(temper() + (int) Json.number(mount, "attempt_temper_mod", 5));
        return false;
    }

    /**
     * How close the entity is to accepting a rider, which starts somewhere between `min_temper` and
     * `max_temper` and is kept in the add-on state beside the owner it leads to.
     */
    private int temper() {
        Object kept = ServerSession.stateOf(owner).property(owner.getUUID(), "temper");
        if (kept instanceof Number number) return number.intValue();

        JsonObject mount = owner.components().live("minecraft:tamemount");
        int low = (int) Json.number(mount, "min_temper", 0);
        int high = Math.max(low, (int) Json.number(mount, "max_temper", 100));
        int starting = Goals.between(owner.getRandom(), low, high);
        setTemper(starting);
        return starting;
    }

    private void setTemper(int temper) {
        ServerSession.stateOf(owner).setProperty(owner.getUUID(), "temper", (double) temper);
    }

    /** Belongs to the player from now on, unless a script refuses it, and says so to the pack. */
    private void tame(Player player, String event) {
        if (WorldEvents.tamingRefused(owner, player)) return;

        ServerSession.stateOf(owner).setProperty(owner.getUUID(), "is_tamed", true);
        owner.setOwner(player);
        fire(event);
        WorldEvents.tamed(owner, player);
    }

    /** Runs one of a component's named events, and does nothing when the pack named none. */
    private void fire(String event) {
        if (event != null) EntityEvents.trigger(owner, event, null);
    }

    /** Whether the item offered is one a component lists under the key, by name or as an entry. */
    private static boolean foodOf(JsonObject component, String key, String offered) {
        return Json.list(component, key).stream()
            .anyMatch(element -> element.isJsonPrimitive() ? AddonEntity.names(element.getAsString(), offered)
                : element.isJsonObject()
                    && AddonEntity.names(Json.text(element.getAsJsonObject(), "item", null), offered));
    }
}
