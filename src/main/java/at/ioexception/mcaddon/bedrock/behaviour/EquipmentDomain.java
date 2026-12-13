package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.AddonItems;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The place on an entity a filter's `domain` names: one equipment slot, or one of the five options
 * that name several slots.
 */
public record EquipmentDomain(@Nullable Group group, @Nullable EquipmentSlot slot) {
    /** The `domain` options that name several slots. */
    public enum Group { ANY, ARMOR, HAND, INTERACTION_HAND, INVENTORY }

    private static final List<EquipmentSlot> HANDS = List.of(EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND);

    /** The armour slots Bedrock names, the body among them where Java has one. */
    private static final List<EquipmentSlot> ARMOUR = Arrays.stream(BedrockSlot.values())
        .map(BedrockSlot::java)
        .filter(worn -> !HANDS.contains(worn))
        .toList();

    /**
     * The Java slots that hold what a Bedrock mob keeps in its inventory: a horse's saddle and
     * armour and a llama's carpet. They are the slots that are neither a hand nor humanoid armour.
     */
    private static final List<EquipmentSlot> KEPT_IN_INVENTORY = Arrays.stream(EquipmentSlot.values())
        .filter(worn -> !HANDS.contains(worn))
        .filter(worn -> !List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)
            .contains(worn))
        .toList();

    /** The main slots of a player's inventory, the hotbar included, on every supported version. */
    private static final int PLAYER_SLOTS = 36;

    /**
     * The domain a pack wrote, without regard to case. An absent or empty one is `any`, Bedrock's
     * default, and a name Bedrock has not got is no domain.
     */
    public static @Nullable EquipmentDomain tryFrom(@Nullable String written) {
        if (written == null || written.isBlank()) return new EquipmentDomain(Group.ANY, null);

        String name = written.toUpperCase(Locale.ROOT);
        Group group = Arrays.stream(Group.values())
            .filter(known -> known.name().equals(name))
            .findFirst().orElse(null);
        if (group != null) return new EquipmentDomain(group, null);

        EquipmentSlot named = BedrockSlot.javaOf(written, BedrockSlot.Vocabulary.FILTER);
        return named == null ? null : new EquipmentDomain(null, named);
    }

    /**
     * Every slot of the domain the entity can wear something in, the empty ones as empty stacks.
     *
     * `used` is the hand an interaction of this entity is being asked about. While one is, that
     * hand alone stands for the entity's hands, because Java asks about an interaction once per
     * hand and the interaction then uses that hand's item. With none, `interaction_hand` is the
     * main hand.
     */
    public List<ItemStack> stacks(Entity entity, @Nullable InteractionHand used) {
        if (slot != null) return worn(entity, List.of(slot));

        return switch (group) {
            case HAND -> worn(entity, used == null ? HANDS : List.of(slotOf(used)));
            case INTERACTION_HAND -> worn(entity, List.of(used == null ? EquipmentSlot.MAINHAND : slotOf(used)));
            case ARMOR -> worn(entity, ARMOUR);
            case INVENTORY -> carried(entity);
            case ANY -> Stream.of(worn(entity, used == null ? HANDS : List.of(slotOf(used))),
                worn(entity, ARMOUR), carried(entity)).flatMap(List::stream).toList();
        };
    }

    private static EquipmentSlot slotOf(InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
    }

    /** What the entity holds in each of the slots it can wear something in. */
    private static List<ItemStack> worn(Entity entity, List<EquipmentSlot> slots) {
        if (!(entity instanceof LivingEntity living)) return List.of();

        return slots.stream().filter(slot -> wears(living, slot)).map(living::getItemBySlot).toList();
    }

    /**
     * Whether a slot counts for an entity: one holding an item, one Java lets the entity use, or
     * one an add-on entity's `minecraft:equippable` takes an item for. A zombie has no body slot
     * to be empty.
     */
    private static boolean wears(LivingEntity living, EquipmentSlot slot) {
        return !living.getItemBySlot(slot).isEmpty() || Platform.wearsIn(living, slot)
            || living instanceof AddonEntity addon && equips(addon, slot);
    }

    private static boolean equips(AddonEntity addon, EquipmentSlot slot) {
        return addon.components().list("minecraft:equippable", "slots").stream()
            .filter(JsonElement::isJsonObject)
            .map(accepted -> Json.text(accepted.getAsJsonObject(), "item", null))
            .filter(Objects::nonNull)
            .map(AddonItems::named)
            .filter(Objects::nonNull)
            .anyMatch(item -> addon.getEquipmentSlotForItem(new ItemStack(item)) == slot);
    }

    /** A player's inventory, or a mob's own container beside the slots Bedrock counts as its inventory. */
    private static List<ItemStack> carried(Entity entity) {
        if (entity instanceof Player player) return held(player.getInventory(), PLAYER_SLOTS);

        Container container = entity instanceof AddonEntity addon ? addon.stock().slots()
            : entity instanceof InventoryCarrier carrier ? carrier.getInventory()
            : entity instanceof Container own ? own
            : null;
        List<ItemStack> kept = worn(entity, KEPT_IN_INVENTORY);
        return container == null ? kept
            : Stream.concat(kept.stream(), held(container, container.getContainerSize()).stream()).toList();
    }

    private static List<ItemStack> held(Container container, int slots) {
        return IntStream.range(0, Math.min(slots, container.getContainerSize()))
            .mapToObj(container::getItem).toList();
    }
}
