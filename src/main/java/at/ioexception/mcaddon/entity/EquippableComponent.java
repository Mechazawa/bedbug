package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * `minecraft:equippable`: the slots a player may put an item in, in the order the pack lists them.
 * A slot's place in the list is what Bedrock numbers it by, so an entry that is no object keeps its
 * place as a slot that takes nothing.
 */
public record EquippableComponent(List<Slot> slots) {

    /**
     * @param item    the item the slot takes, or null where it names none
     * @param onEquip the event raised as the item goes in, or null
     */
    public record Slot(@Nullable String item, @Nullable String onEquip) {
    }

    /** Null where the entity carries no `minecraft:equippable` now. */
    public static @Nullable EquippableComponent tryFrom(EntityComponents live) {
        return live.typed(EquippableComponent.class, components -> tryFrom(components.live("minecraft:equippable")));
    }

    /** Null for no body, which is a group or a definition stating no equippable. */
    public static @Nullable EquippableComponent tryFrom(@Nullable JsonObject body) {
        if (body == null) return null;

        return new EquippableComponent(Json.list(body, "slots").stream()
            .map(entry -> entry.isJsonObject()
                ? new Slot(Json.text(entry.getAsJsonObject(), "item", null),
                    Json.text(entry.getAsJsonObject(), "on_equip", null))
                : new Slot(null, null))
            .toList());
    }

    /** The place of the first slot taking the item, or -1 where none does. */
    int slotTaking(String identifier) {
        return java.util.stream.IntStream.range(0, slots.size())
            .filter(index -> AddonEntity.names(slots.get(index).item(), identifier))
            .findFirst()
            .orElse(-1);
    }
}
