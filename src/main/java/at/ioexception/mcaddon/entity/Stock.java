package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.ServerEntityDefinition;
import at.ioexception.mcaddon.registry.AddonItems;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Arrays;

/**
 * What an add-on entity carries: the slots `minecraft:inventory` or `minecraft:strength` give it,
 * what `minecraft:shareables` lets it pick up, and who may open the slots.
 */
public final class Stock {
    private final AddonEntity owner;
    private SimpleContainer slots;

    Stock(AddonEntity owner) {
        this.owner = owner;
    }

    /** The slots the entity's live components give it, or null while it has none. */
    public Container slots() {
        return slots;
    }

    /**
     * Sizes the container by whichever component asks for one at this moment.
     *
     * `minecraft:inventory` states the number of slots outright and `minecraft:strength` states how
     * much the entity can carry, three slots per point in both editions. With both, the inventory's
     * `additional_slots_per_strength` gives the slots per point, up to its `inventory_size`. Either
     * arrives with the group that gives the entity something to carry things for, so the container
     * is built again whenever the number of slots the pack asks for has moved. What was in it is
     * carried across, because the items belong to the entity rather than to the group that asked
     * for the room.
     */
    final void resize() {
        EntityComponents components = owner.components();
        int size = 0;
        int strength = (int) Math.min(components.number("minecraft:strength", "value", 1),
            components.number("minecraft:strength", "max", 5));
        int perStrength = (int) components.number("minecraft:inventory", "additional_slots_per_strength", 0);
        if (components.has("minecraft:inventory")) {
            size = Math.max(1, (int) components.number("minecraft:inventory", "inventory_size", 5));
            if (perStrength > 0 && components.has("minecraft:strength")) {
                size = Math.max(1, Math.min(size, perStrength * strength));
            }
        } else if (components.has("minecraft:strength")) {
            size = Math.max(1, strength * 3);
        }
        if (size == 0 || (slots != null && slots.getContainerSize() == size)) return;

        SimpleContainer sized = new SimpleContainer(size);
        if (slots != null) {
            for (int slot = 0; slot < Math.min(size, slots.getContainerSize()); slot++) {
                sized.setItem(slot, slots.getItem(slot));
            }
        }
        slots = sized;
    }

    /**
     * Takes what the dropped stack holds into wherever the entity keeps things, and answers whether
     * any of it fitted.
     */
    public boolean pickUp(ItemEntity dropped) {
        // `singular_pickup` is the pack asking for one of the stack rather than all of it.
        ItemStack taken = dropped.getItem().copy();
        if (owner.components().flag("minecraft:shareables", "singular_pickup", false)) {
            taken.setCount(1);
        }
        taken.setCount(Math.min(taken.getCount(), roomFor(taken)));
        if (taken.isEmpty() || !stow(taken)) return false;

        dropped.getItem().shrink(taken.getCount());
        if (dropped.getItem().isEmpty()) dropped.discard();
        return true;
    }

    /**
     * Puts one item where the pack said this entity keeps what it collects.
     *
     * `minecraft:inventory` gives the entity slots of its own, which is what a pack describes for
     * something that hauls goods. Without it the item goes to the slot Java would wear it in, a
     * hand for most things and the head for a helmet. False when there is nowhere left to put it.
     */
    private boolean stow(ItemStack stack) {
        if (slots != null) return slots.addItem(stack).isEmpty();

        EquipmentSlot slot = owner.getEquipmentSlotForItem(stack);
        if (!owner.getItemBySlot(slot).isEmpty()) return false;

        owner.setItemSlot(slot, stack);
        return true;
    }

    /**
     * Whether the pack's `shareables` list allows this item.
     *
     * An entity with no list wants nothing: `can_pickup_any_item` on the pickup behaviour is how a
     * pack says otherwise. `all_items` is the pack saying the list is a preference rather than a
     * gate, so an entity declaring it takes whatever it finds.
     */
    public boolean shareable(ItemStack stack) {
        JsonObject body = owner.components().live("minecraft:shareables");
        if (body == null || roomFor(stack) <= 0) return false;
        if (ServerEntityDefinition.flag(body, "all_items", false)) return true;
        return AddonEntity.named(body, "items", stack);
    }

    /**
     * How many more of the item the entity will hold: the `max_amount` of the first entry naming
     * it, or `all_items_max_amount` for anything else, less what it holds already. A cap of -1, which
     * Bedrock writes for none, leaves no limit.
     */
    private int roomFor(ItemStack stack) {
        JsonObject body = owner.components().live("minecraft:shareables");
        String id = AddonItems.identifierOf(stack.getItem());
        int cap = Json.list(body, "items").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .filter(entry -> AddonEntity.names(Goals.text(entry, "item"), id))
            .findFirst()
            .map(entry -> (int) Json.number(entry, "max_amount", -1))
            .orElse((int) Json.number(body, "all_items_max_amount", -1));
        if (cap < 0) return Integer.MAX_VALUE;

        int held = (slots == null ? 0 : slots.countItem(stack.getItem()))
            + Arrays.stream(EquipmentSlot.values())
                .map(owner::getItemBySlot)
                .filter(worn -> worn.is(stack.getItem()))
                .mapToInt(ItemStack::getCount)
                .sum();
        return Math.max(0, cap - held);
    }

    /**
     * `minecraft:item_hopper` takes what is in the container above the entity.
     *
     * A Bedrock hopper minecart is described this way, and what it does is a hopper's: one item per
     * pull, out of whatever is directly overhead, into the inventory the pack gave the entity.
     */
    final void drawFromHopper() {
        if (!owner.components().has("minecraft:item_hopper") || slots == null) return;
        if (!(owner.level().getBlockEntity(owner.blockPosition().above()) instanceof Container above)) return;

        for (int slot = 0; slot < above.getContainerSize(); slot++) {
            ItemStack held = above.getItem(slot);
            if (held.isEmpty()) continue;

            ItemStack one = held.split(1);
            if (slots.addItem(one).isEmpty()) {
                above.setChanged();
                return;
            }
            held.grow(1);
            return;
        }
    }

    /** Leaves what the entity carries in its inventory on the ground where it stands. */
    public void dropAll() {
        if (slots == null) return;

        Containers.dropContents(owner.level(), owner.blockPosition(), slots);
        slots.clearContent();
    }

    /**
     * What a mob was hauling belongs on the ground once it is dead, the same as a chest's does,
     * unless `private` says the inventory goes with it.
     */
    final void dropOnDeath() {
        if (slots != null && !owner.components().flag("minecraft:inventory", "private", false)) {
            Containers.dropContents(owner.level(), owner.blockPosition(), slots);
        }
    }

    /**
     * Opens the entity's slots to the player where its `container_type` lets a player open them: a
     * chest kind on any use, and a horse's saddlebags while the player crouches, as Bedrock's horse
     * opens them. True as well when the player already has them open, so the other hand's use does
     * not open them a second time.
     */
    final boolean openTo(Player player) {
        String type = owner.components().text("minecraft:inventory", "container_type");
        if (slots == null || type == null) return false;
        boolean opens = switch (type) {
            case "horse" -> player.isCrouching();
            case "container", "minecart_chest", "chest_boat", "hopper", "minecart_hopper" -> true;
            default -> false;
        };
        if (!opens) return false;

        show(player);
        return true;
    }

    /**
     * Whether the inventory key of a player riding the entity opens its slots, as it opens a tamed
     * horse's in Bedrock. Both sides answer it, the client from the groups the server sent it.
     */
    public boolean opensToRider() {
        return "horse".equals(owner.components().text("minecraft:inventory", "container_type"));
    }

    /** Opens the entity's slots to a player riding it, where {@link #opensToRider} says they open. */
    public boolean openToRider(Player player) {
        if (slots == null || !owner.hasPassenger(player) || !opensToRider()) return false;

        show(player);
        return true;
    }

    private void show(Player player) {
        if (!(player.containerMenu instanceof StockMenu open && open.belongsTo(owner))) {
            player.openMenu(StockMenu.of(owner, slots));
        }
    }

    /** Files each stack the entity carries with the slot it sits in. */
    final void writeTo(JsonObject saved, DynamicOps<JsonElement> ops) {
        if (slots == null) return;

        JsonArray filed = new JsonArray();
        for (int slot = 0; slot < slots.getContainerSize(); slot++) {
            ItemStack stack = slots.getItem(slot);
            if (stack.isEmpty()) continue;
            JsonObject entry = new JsonObject();
            entry.addProperty("slot", slot);
            ItemStack.CODEC.encodeStart(ops, stack).result().ifPresent(json -> entry.add("stack", json));
            filed.add(entry);
        }
        saved.add("inventory", filed);
    }

    /** Puts each filed stack back in its slot, where the entity still has that slot. */
    final void readFrom(JsonObject saved, DynamicOps<JsonElement> ops) {
        for (JsonElement element : Json.list(saved, "inventory")) {
            JsonObject entry = element.getAsJsonObject();
            int slot = entry.get("slot").getAsInt();
            if (slots == null || slot >= slots.getContainerSize() || !entry.has("stack")) continue;
            ItemStack.CODEC.parse(ops, entry.get("stack")).result().ifPresent(stack -> slots.setItem(slot, stack));
        }
    }
}
