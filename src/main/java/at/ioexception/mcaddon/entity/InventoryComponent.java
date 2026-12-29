package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * `minecraft:inventory`: how many slots an entity has, who may open them and whether a hopper
 * reaches them.
 *
 * @param keptOnDeath   `private`, which takes what the entity carries with it when it dies
 * @param containerType the screen the slots open in, or null where the pack names none
 */
public record InventoryComponent(int inventorySize, int additionalSlotsPerStrength, boolean keptOnDeath,
                                 @Nullable String containerType, boolean canBeSiphonedFrom) {

    /** Null where the entity carries no `minecraft:inventory` now. */
    public static @Nullable InventoryComponent tryFrom(EntityComponents live) {
        return live.typed(InventoryComponent.class, components -> tryFrom(components.live("minecraft:inventory")));
    }

    /** Null for no body, which is a group or a definition stating no inventory. */
    public static @Nullable InventoryComponent tryFrom(@Nullable JsonObject body) {
        if (body == null) return null;

        return new InventoryComponent((int) Json.number(body, "inventory_size", 5),
            (int) Json.number(body, "additional_slots_per_strength", 0), Json.flag(body, "private", false),
            Json.text(body, "container_type", null), Json.flag(body, "can_be_siphoned_from", false));
    }

    /**
     * The slots the entity has. With `minecraft:strength` as well, `additional_slots_per_strength`
     * gives the slots per point of strength, up to `inventory_size`.
     *
     * @param strength the points of `minecraft:strength`, or null where the entity carries none
     */
    int slots(@Nullable Integer strength) {
        int stated = Math.max(1, inventorySize);
        return additionalSlotsPerStrength > 0 && strength != null
            ? Math.max(1, Math.min(stated, additionalSlotsPerStrength * strength)) : stated;
    }

    /**
     * Whether using the entity opens its slots to the player: a chest kind on any use, and a horse's
     * saddlebags while the player crouches, as Bedrock's horse opens them.
     */
    boolean opensTo(Player player) {
        return containerType != null && switch (containerType) {
            case "horse" -> player.isCrouching();
            case "container", "minecart_chest", "chest_boat", "hopper", "minecart_hopper" -> true;
            default -> false;
        };
    }

    /** Whether the inventory key of a player riding the entity opens its slots, as a horse's do. */
    boolean opensToRider() {
        return "horse".equals(containerType);
    }
}
