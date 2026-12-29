package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.mixin.JumpingAccessor;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.registry.AddonItems;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * How a player drives an add-on entity: who steers it, where the rider's keys send it, how fast it
 * goes and the boost a `minecraft:boostable` item buys. The jump key is {@link MountJump}'s.
 */
final class Steering {
    private final AddonEntity mount;
    private int boostedUntilTick = -1;
    private boolean boosting;

    Steering(AddonEntity mount) {
        this.mount = mount;
    }

    /**
     * Who is steering, which is what turns a passenger into a driver, given the one Java picks.
     *
     * Bedrock splits the ways an entity can be steered across four components, and Java asks one
     * question: which passenger, if any, the entity takes its movement from. A pack naming any of
     * the four is describing a mount a player drives, so the first player aboard is the driver.
     */
    final LivingEntity driver(LivingEntity java) {
        if (!steerable()) return java;
        // `minecraft:out_of_control` is the mount taken out of its rider's hands, which Bedrock
        // switches on while a boat is over a bubble column and nobody aboard can steer it.
        if (mount.components().has("minecraft:out_of_control")) return null;

        return mount.getPassengers().stream()
            .filter(Player.class::isInstance)
            .map(Player.class::cast)
            .filter(this::holdsTheReins)
            .findFirst()
            .map(LivingEntity.class::cast)
            .orElse(java);
    }

    private boolean steerable() {
        EntityComponents components = mount.components();
        return components.has("minecraft:input_ground_controlled")
            || components.has("minecraft:free_camera_controlled")
            || components.has("minecraft:item_controllable")
            || components.has("minecraft:behavior.controlled_by_player");
    }

    /**
     * Whether the rider is holding what `minecraft:item_controllable` says steers this entity.
     *
     * A pack naming no such component is describing a mount steered by sitting on it, which is what
     * every rider does.
     */
    private boolean holdsTheReins(Player rider) {
        JsonObject reins = mount.components().live("minecraft:item_controllable");
        if (reins == null) return true;

        String held = AddonItems.identifierOf(rider.getMainHandItem().getItem());
        return Json.list(reins, "control_items").stream()
            .anyMatch(item -> item.isJsonPrimitive() && AddonEntity.names(item.getAsString(), held));
    }

    /**
     * Where the rider is asking the entity to go, given what Java makes of the rider's keys.
     *
     * `minecraft:input_ground_controlled` is the pair of axes a player walks with; a free camera adds
     * the rise and fall, which Bedrock scales apart from the rest, so the sideways and backwards
     * modifiers are read off the component rather than left at Java's own.
     */
    final Vec3 input(Player rider, Vec3 asked, Vec3 java) {
        if (!steerable()) return java;

        EntityComponents components = mount.components();
        double sideways = asked.x
            * components.number("minecraft:free_camera_controlled", "strafe_speed_modifier", 0.4) * 2.5;
        double forward = asked.z < 0
            ? asked.z * components.number("minecraft:free_camera_controlled", "backwards_movement_modifier", 0.5) * 2
            : asked.z;
        double vertical = components.has("minecraft:vertical_movement_action")
            && ((JumpingAccessor) rider).mcaddon$jumping()
            ? components.number("minecraft:vertical_movement_action", "vertical_velocity", 0.5) : 0;
        return new Vec3(sideways, vertical, forward);
    }

    /** How fast a driven mount goes, which Bedrock scales off the entity's own movement speed. */
    final float speed(float java) {
        EntityComponents components = mount.components();
        if (!components.has("minecraft:behavior.controlled_by_player")) return java;
        return (float) (mount.getAttributeValue(Attributes.MOVEMENT_SPEED)
            * components.number("minecraft:behavior.controlled_by_player", "mount_speed_multiplier", 1));
    }

    /**
     * `minecraft:boostable` lets whoever is riding spend an item to go faster for a while.
     *
     * The item is the rider's own and the speed is the mount's, so the two only meet while somebody
     * is aboard. Bedrock spends durability off the item and can swap it for another; both are what
     * a carrot on a stick does in Java as well.
     */
    final void boost() {
        EntityComponents components = mount.components();
        if (!components.has("minecraft:boostable")) return;

        boolean boosted = boostedUntilTick > mount.tickCount;
        if (boosted != boosting) {
            boosting = boosted;
            // The speed itself rather than the movement it produced: scaling a velocity that the
            // next tick builds on again makes a mount that never stops getting faster.
            PlatformMobs.scaleSpeed(mount, boosted
                ? components.number("minecraft:boostable", "speed_multiplier", 1.35) : 1);
        }
        if (boosted) return;
        if (!(mount.getControllingPassenger() instanceof Player rider)) return;

        boolean paid = components.list("minecraft:boostable", "boost_items").stream()
            .filter(JsonElement::isJsonObject)
            .anyMatch(entry -> spendBoost(rider, entry.getAsJsonObject()));
        if (paid) {
            boostedUntilTick = mount.tickCount
                + (int) (components.number("minecraft:boostable", "duration", 3) * Goals.TICKS_PER_SECOND);
        }
    }

    /** Whether the rider was holding this boost item, and has now paid for the boost with it. */
    private boolean spendBoost(Player rider, JsonObject entry) {
        Item wanted = itemNamed(Json.text(entry, "item", null));
        ItemStack held = rider.getMainHandItem();
        if (wanted == null || held.getItem() != wanted) return false;

        Item becomes = itemNamed(Json.text(entry, "replace_item", null));
        if (becomes != null) {
            rider.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(becomes));
        } else {
            held.shrink(1);
        }
        return true;
    }

    /** A Bedrock item name, which is as often written without its namespace as with it. */
    private static Item itemNamed(String bedrock) {
        if (bedrock == null) return null;

        return AddonItems.named(bedrock.contains(":") ? bedrock : "minecraft:" + bedrock);
    }
}
