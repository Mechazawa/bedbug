package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.bedrock.behaviour.DamageCause;
import at.ioexception.mcaddon.bedrock.behaviour.ItemDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.SwingSounds;
import at.ioexception.mcaddon.item.DurabilitySensor;
import at.ioexception.mcaddon.item.Repairable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Set;

/**
 * What an item a behaviour pack declares says about it beyond what its registered item holds.
 *
 * Everything here is kept beside the item rather than on it, which is what lets a definition of
 * the same item from another release of its add-on take over. A nullable part is one the pack does
 * not state.
 *
 * @param projectile the entity `minecraft:projectile` says the item flies as
 * @param cooldown how long `minecraft:cooldown` keeps the item busy, in seconds, or nothing
 * @param bagLimit how much the item holds as a bag, in Bedrock's weight units, of which a stack of
 *     64 weighs 64
 * @param storageWeight what one of the item weighs inside a bag, or -1 where Java's own weight stands
 * @param keptDropped whether `minecraft:should_despawn` lets a dropped stack lie there forever
 * @param absorbs the causes `minecraft:damage_absorption` spends the item's durability on
 */
public record AddonItem(Item item, Set<String> componentNames, String projectile, KineticTimings kinetic,
    float cooldown, SwingSounds swings, DurabilitySensor sensor, Repairable repairs, int bagLimit,
    int storageWeight, boolean dyeable, boolean keptDropped, boolean offHandRefused, boolean clipsLiquid,
    Set<DamageCause> absorbs) {

    /** The durations `minecraft:kinetic_weapon` states, in ticks, which a pack reads back by name. */
    public record KineticTimings(int delay, int damage, int knockback, int dismount) {
    }

    /** The slots Bedrock takes an absorbing item from, which are the ones armour is worn in. */
    private static final List<EquipmentSlot> ARMOUR = List.of(EquipmentSlot.HEAD,
        EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);

    /** What a pack's own item stands for, or null for an item of the game's own. */
    public static AddonItem tryFrom(Item item) {
        return AddonItems.BOUND.get(item);
    }

    public static AddonItem tryFrom(ItemStack stack) {
        return tryFrom(stack.getItem());
    }

    static AddonItem of(Item item, ItemDefinition definition) {
        // What a pack stated, kept beside the item so every version answers the same number, even
        // where the game has no component of its own to hold it.
        KineticTimings kinetic = definition.components().containsKey("minecraft:kinetic_weapon")
            ? new KineticTimings((int) definition.number("minecraft:kinetic_weapon", "delay", 0f),
                maxDuration(definition, "damage_conditions"),
                maxDuration(definition, "knockback_conditions"),
                maxDuration(definition, "dismount_conditions"))
            : null;
        // Bedrock caps a bag at 64 and has no weight below nothing.
        int bagLimit = definition.components().containsKey("minecraft:storage_weight_limit")
            ? Math.max(0, Math.min(64, Math.round(
                definition.number("minecraft:storage_weight_limit", "max_weight_limit", 64f))))
            : 64;
        int storageWeight = definition.components().containsKey("minecraft:storage_weight_modifier")
            ? Math.max(0, Math.round(
                definition.number("minecraft:storage_weight_modifier", "weight_in_storage_item", 4f)))
            : -1;

        return new AddonItem(item, Set.copyOf(definition.components().keySet()),
            definition.text("minecraft:projectile", "projectile_entity"), kinetic,
            Math.max(0f, definition.number("minecraft:cooldown", "duration", 0f)),
            SwingSounds.tryFrom(definition), DurabilitySensor.tryFrom(definition),
            Repairable.tryFrom(definition), bagLimit, storageWeight, definition.dyeColour() >= 0,
            definition.components().containsKey("minecraft:should_despawn")
                && !definition.declaredTrue("minecraft:should_despawn"),
            // The two editions disagree about the default: Java takes anything in the off hand and
            // Bedrock takes nothing there until `allow_off_hand` says so, which is why a pack's own
            // item is refused whether or not it declares the component.
            !definition.declaredTrue("minecraft:allow_off_hand"),
            definition.declaredTrue("minecraft:liquid_clipped"),
            // A worn item spends its own durability on an absorbed hit, so one with none absorbs nothing.
            definition.durability() > 0 ? Set.copyOf(definition.absorbedCauses()) : Set.of());
    }

    /** How long one of a kinetic weapon's effects lasts, in ticks, or nothing where it never applies. */
    private static int maxDuration(ItemDefinition definition, String field) {
        ItemDefinition.KineticCondition declared = definition.kineticCondition(field);
        return declared == null ? 0 : declared.durationTicks();
    }

    /** How much a bag holds: what a pack's own bag states, and 64 for any other, as Java's bundle holds. */
    public static int bagLimitOf(Item bag) {
        return tryFrom(bag) instanceof AddonItem own ? own.bagLimit : 64;
    }

    /**
     * What one of an item weighs inside a bag, where its `minecraft:storage_weight_modifier` says,
     * or -1 where Java's own weight stands.
     *
     * Bedrock keeps an item stating a weight of nothing out of every bag. It is answered as more
     * than any bag holds, which keeps it out the same way and never has a bag divide by nothing.
     */
    public static int bagWeightOf(Item item) {
        int stated = tryFrom(item) instanceof AddonItem own ? own.storageWeight : -1;
        return stated == 0 ? 65 : stated;
    }

    /**
     * The entity an item launches when something fires it.
     *
     * `minecraft:projectile` on the ammunition says what flies. Ammunition with no such component is
     * one of the game's own, where the entity carries the item's name: an arrow fires an arrow.
     */
    public static String projectileOf(Item ammunition) {
        return tryFrom(ammunition) instanceof AddonItem own && own.projectile != null ? own.projectile
            : BuiltInRegistries.ITEM.getKey(ammunition).toString();
    }

    /**
     * Lets a dropped stack lie there forever where the pack asked it to.
     *
     * Bedrock states that on the item and Java counts the five minutes on the entity carrying it, so
     * the answer is given to each drop as it comes into the world.
     */
    public void dropped(ItemEntity dropped) {
        if (keptDropped) dropped.setUnlimitedLifetime();
    }

    /**
     * Shows what `minecraft:durability_sensor` asks for, as a stack of this item takes damage.
     *
     * The durability the sensor measures is what the stack has left, which Java counts from the
     * other end as the damage done to it.
     */
    public void durabilityLost(ItemStack stack, LivingEntity holder) {
        if (sensor != null && holder.level() instanceof ServerLevel level) {
            sensor.reached(level, holder, stack.getMaxDamage() - stack.getDamageValue());
        }
    }

    /**
     * Spends a worn item's durability instead of hurting whoever wears it.
     *
     * Bedrock ignores whatever damage is left over once the item has taken what it can, so a hit an
     * armour slot absorbs never reaches the wearer at all. The item breaks where the hit costs more
     * than it has left, which is what spends the last of its durability.
     */
    public static boolean absorbed(LivingEntity hurt, DamageSource source, float amount) {
        return ARMOUR.stream().map(hurt::getItemBySlot)
            .anyMatch(worn -> tryFrom(worn) instanceof AddonItem own && own.absorb(worn, source, amount));
    }

    private boolean absorb(ItemStack worn, DamageSource source, float amount) {
        if (!worn.isDamageableItem() || absorbs.stream().noneMatch(cause -> cause.matches(source))) {
            return false;
        }

        int spent = worn.getDamageValue() + Math.max(1, (int) Math.ceil(amount));
        if (spent >= worn.getMaxDamage()) {
            worn.shrink(1);
        } else {
            worn.setDamageValue(spent);
        }
        return true;
    }
}
