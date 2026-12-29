package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockSlot;
import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.convert.BedrockSoundNames;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.platform.PlatformLoot;
import at.ioexception.mcaddon.registry.AddonItems;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What a player using an add-on entity can do to it by the components its pack wrote: breed one
 * with its spawn egg, bribe, heal, dress, hand it an item, sit it down, or run one of the
 * `minecraft:interact` interactions. Each answers true when it took the click.
 */
final class Interactions {
    /** How long a bribe buys, in ticks of the entity's own age. */
    private static final int BRIBE_TICKS = 1200;
    /** What an interaction states that Java has no place for. */
    private static final List<String> INTERACT_UNREAD = List.of("interact_text", "vibration");

    private final AddonEntity mob;
    private int bribedUntilTick;
    private int bribeReadyAt;
    /** The game tick before which `minecraft:interact` answers nobody, which an interaction's `cooldown` sets. */
    private long interactReadyAt;

    Interactions(AddonEntity mob) {
        this.mob = mob;
    }

    /**
     * Using this entity's own spawn egg on it, which Bedrock takes as asking for another.
     *
     * A pack states the behaviour in `minecraft:spawn_egg_interaction`; what it means is the egg
     * spawns a young one beside the entity rather than a full grown one somewhere else.
     */
    final boolean bredBySpawnEgg(Player player, InteractionHand hand) {
        if (!mob.components().has("minecraft:spawn_egg_interaction")) return false;
        if (!(mob.level() instanceof ServerLevel level)) return false;

        ItemStack held = player.getItemInHand(hand);
        String egg = BuiltInRegistries.ITEM.getKey(held.getItem()).getPath();
        if (!egg.endsWith("_spawn_egg")) return false;

        Entity child = PlatformMobs.createMob(mob.getType(), level);
        if (child == null) return false;

        if (!player.getAbilities().instabuild) held.shrink(1);
        PlatformMobs.placeAt(child, mob.getX(), mob.getY(), mob.getZ(), mob.getYRot(), 0f);
        if (child instanceof AddonEntity young) {
            young.beBorn();
            young.inherit(mob, mob);
        }
        level.addFreshEntity(child);
        return true;
    }

    /**
     * Being handed one of the items `minecraft:bribeable` names, which buys the entity's company.
     *
     * Whoever pays becomes the owner a pack's own following behaviours read, which is what makes a
     * bribed entity swim after the player who fed it. The cooldown the component carries is the
     * wait before another bribe can be paid, and the bribe itself lasts the minute Bedrock gives it.
     */
    final boolean bribed(Player player, InteractionHand hand) {
        EntityComponents components = mob.components();
        if (!components.has("minecraft:bribeable") || bribeReadyAt > mob.tickCount) return false;

        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) return false;

        String id = AddonItems.identifierOf(held.getItem());
        boolean wanted = components.list("minecraft:bribeable", "bribe_items").stream()
            .anyMatch(item -> item.isJsonPrimitive() && AddonEntity.names(item.getAsString(), id));
        if (!wanted) return false;

        if (!player.getAbilities().instabuild) held.shrink(1);
        bribedUntilTick = mob.tickCount + BRIBE_TICKS;
        bribeReadyAt = mob.tickCount
            + (int) (components.number("minecraft:bribeable", "bribe_cooldown", 2) * Goals.TICKS_PER_SECOND);
        mob.setOwner(player);
        return true;
    }

    /** A pack's controllers read a paid bribe back as `q.is_bribed`, for as long as it lasts. */
    final void wearOffBribe() {
        if (!mob.components().has("minecraft:bribeable")) return;

        boolean bribed = bribedUntilTick > mob.tickCount;
        if (bribed != Boolean.TRUE.equals(mob.value("is_bribed"))) mob.setValue("is_bribed", bribed);
    }

    /**
     * Being handed one of the foods `minecraft:healable` names, which puts the health back.
     *
     * `force_use` is what lets a pack have the food eaten even by an entity that is already whole,
     * which matters when the entry also carries effects.
     */
    final boolean healed(Player player, InteractionHand hand) {
        EntityComponents components = mob.components();
        if (!components.has("minecraft:healable")) return false;

        ItemStack held = player.getItemInHand(hand);
        boolean forced = components.number("minecraft:healable", "force_use", 0) != 0;
        if (held.isEmpty() || (!forced && mob.getHealth() >= mob.getMaxHealth())) return false;
        if (!Filter.parse(components.live("minecraft:healable").get("filters"))
            .matches(Filter.Context.ofInteraction(mob, player, hand))) {
            return false;
        }

        String id = AddonItems.identifierOf(held.getItem());
        return components.list("minecraft:healable", "items").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .filter(food -> AddonEntity.names(Json.text(food, "item", null), id))
            .findFirst()
            .map(food -> {
                mob.heal((float) Json.number(food, "heal_amount", 1));
                if (!player.getAbilities().instabuild) held.shrink(1);
                return true;
            })
            .orElse(false);
    }

    /**
     * Putting an item on the entity, which is what `minecraft:equippable` lets a player do.
     *
     * Bedrock lists the slots and what each accepts; what a pack uses this for is a saddle or a
     * piece of armour on something Java would not otherwise let a player dress.
     */
    final boolean equippedBy(Player player, InteractionHand hand) {
        if (!mob.components().has("minecraft:equippable")) return false;

        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) return false;

        String id = AddonItems.identifierOf(held.getItem());
        List<JsonElement> slots = mob.components().list("minecraft:equippable", "slots");
        for (int index = 0; index < slots.size(); index++) {
            if (!slots.get(index).isJsonObject()) continue;
            JsonObject slot = slots.get(index).getAsJsonObject();
            if (!AddonEntity.names(Json.text(slot, "item", null), id)) continue;

            mob.setItemSlot(slotFor(held, index), held.split(1));
            mob.fire(Json.text(slot, "on_equip", null));
            return true;
        }
        return false;
    }

    /**
     * Where an equippable slot's item goes.
     *
     * Java picks the slot off the item itself, which is right for a helmet and for a saddle alike.
     * Bedrock's second equippable slot has no Java counterpart, and
     * `minecraft:entity_armor_equipment_slot_mapping` is where a pack says which armour slot it
     * means; without one the game puts it on the chest, the same as Bedrock's own older worlds.
     */
    private EquipmentSlot slotFor(ItemStack held, int index) {
        if (index != 1 || !mob.components().has("minecraft:entity_armor_equipment_slot_mapping")) {
            return mob.getEquipmentSlotForItem(held);
        }

        EquipmentSlot mapped = BedrockSlot.javaOf(
            mob.components().text("minecraft:entity_armor_equipment_slot_mapping", "slot"),
            BedrockSlot.Vocabulary.COMMAND);
        return mapped == null ? EquipmentSlot.CHEST : mapped;
    }

    /**
     * Handing the entity something it was waiting for, which raises the pack's own event.
     *
     * `minecraft:giveable` is how a pack trades without a trade table: the entity takes the item and
     * its event decides what that was worth.
     */
    final boolean givenTo(Player player, InteractionHand hand) {
        if (!mob.components().has("minecraft:giveable")) return false;

        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) return false;

        String id = AddonItems.identifierOf(held.getItem());
        return mob.components().list("minecraft:giveable", "triggers").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .filter(trigger -> Json.list(trigger, "items").stream()
                .anyMatch(item -> item.isJsonPrimitive() && AddonEntity.names(item.getAsString(), id)))
            .findFirst()
            .map(trigger -> {
                if (!player.getAbilities().instabuild) held.shrink(1);
                JsonObject given = trigger.getAsJsonObject("on_give");
                mob.fire(given == null ? null : Json.text(given, "event", null));
                return true;
            })
            .orElse(false);
    }

    /** `minecraft:sittable` is an entity a player sits down and stands up again by clicking it. */
    final boolean satDown(Player player) {
        if (!mob.components().has("minecraft:sittable")
            || !player.getItemInHand(InteractionHand.MAIN_HAND).isEmpty()) {
            return false;
        }

        boolean sitting = mob.getPose() == Pose.SITTING;
        mob.setPose(sitting ? Pose.STANDING : Pose.SITTING);
        if (!sitting) mob.getNavigation().stop();

        mob.fire(mob.namedEvent("minecraft:sittable", sitting ? "stand_event" : "sit_event"));
        return true;
    }

    /** True when one of the pack's interactions applied, which is what consumes the click. */
    final boolean interact(Player player, InteractionHand hand) {
        JsonObject component = mob.components().live("minecraft:interact");
        if (component == null || mob.tickCount < interactReadyAt || !(mob.level() instanceof ServerLevel level)) {
            return false;
        }

        for (JsonElement element : Json.list(component, "interactions")) {
            if (!element.isJsonObject()) continue;
            JsonObject interaction = element.getAsJsonObject();

            JsonObject onInteract = interaction.getAsJsonObject("on_interact");
            Filter filter = Filter.parse(onInteract == null ? null : onInteract.get("filters"));
            if (!filter.matches(Filter.Context.ofInteraction(mob, player, hand))) continue;

            GapReport.current().unsupportedFields("minecraft:interact", interaction, INTERACT_UNREAD);
            ItemStack held = player.getItemInHand(hand);
            double cooldown = Json.number(interaction, "cooldown", 0);
            if (cooldown > 0) interactReadyAt = mob.tickCount + (long) (cooldown * 20);
            if (Json.flag(interaction, "swing", false)) PlatformMobs.swing(player, hand, false);
            soundsOf(interaction.get("play_sounds")).forEach(sound -> mob.playSound(sound, 1f, 1f));
            if (!player.getAbilities().instabuild) {
                if (Json.flag(interaction, "use_item", false)) held.shrink(1);
                int damage = (int) Json.number(interaction, "hurt_item", 0);
                if (damage > 0) {
                    held.hurtAndBreak(damage, player,
                        hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
                }
            }
            String table = tableOf(interaction.get("spawn_items"));
            Identifier named = table == null ? null : mob.kind().lootTable(table, mob.level().getServer());
            if (named != null) {
                PlatformLoot.rollLoot(level, named, mob).forEach(stack -> level.addFreshEntity(
                    new ItemEntity(level, mob.getX(), mob.getY(0.5), mob.getZ(), stack)));
            }
            String event = onInteract == null ? null : Json.text(onInteract, "event", null);
            if (event != null) EntityEvents.trigger(mob, event, player);
            return true;
        }
        return false;
    }

    private static String tableOf(JsonElement written) {
        return written != null && written.isJsonObject() ? Json.text(written.getAsJsonObject(), "table", null) : null;
    }

    /** The sounds a `play_sounds` field names, which Bedrock writes as one name or a list of them. */
    private static List<SoundEvent> soundsOf(JsonElement written) {
        List<String> names = new ArrayList<>();
        if (written != null && written.isJsonPrimitive()) names.add(written.getAsString());
        if (written != null && written.isJsonArray()) {
            written.getAsJsonArray().forEach(name -> names.add(name.getAsString()));
        }
        return names.stream()
            .map(BedrockSoundNames::javaForEvent)
            .filter(Objects::nonNull)
            .map(java -> AddonEntity.sound(java, null))
            .filter(Objects::nonNull)
            .toList();
    }
}
