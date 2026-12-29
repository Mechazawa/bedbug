package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockSlot;
import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.registry.AddonBlocks;
import at.ioexception.mcaddon.server.ServerSession;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.Map;

/**
 * The events a pack raises when something happens to an add-on entity that Java hands it no hook
 * for: the block it stands in, a block broken nearby, its equipment changing, catching fire, leaving
 * or reaching the ground, and a hunt it celebrates. Each is noticed by comparing with the last tick.
 */
final class Notices {
    private final AddonEntity mob;
    private String lastBlockInside;
    private int celebrateUntilTick = -1;
    private int nextCheerAt;
    private final Map<EquipmentSlot, ItemStack> wornLastTick = new EnumMap<>(EquipmentSlot.class);
    private boolean wasAlight;
    private boolean wasOnGround = true;

    Notices(AddonEntity mob) {
        this.mob = mob;
    }

    /**
     * `minecraft:inside_block_notifier` fires an event while the entity stands inside a named block.
     *
     * Bedrock lists each block with the event for entering it and the event for leaving it, so what
     * is remembered between ticks is which of them the entity was in last.
     */
    final void blockItIsIn() {
        if (!mob.components().has("minecraft:inside_block_notifier")) return;

        String inside = AddonBlocks.identifierOf(mob.level().getBlockState(mob.blockPosition()));
        if (inside.equals(lastBlockInside)) return;

        mob.components().list("minecraft:inside_block_notifier", "block_list").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .filter(entry -> blockNameOf(entry) != null)
            .forEach(entry -> {
                String named = blockNameOf(entry);
                if (named.equals(inside)) mob.fire(Goals.event(entry, "entered_block_event"));
                if (named.equals(lastBlockInside)) mob.fire(Goals.event(entry, "exited_block_event"));
            });
        lastBlockInside = inside;
    }

    /**
     * A block descriptor names itself either bare or under `name`, in both shapes a pack writes,
     * and is answered under the id a block in the world reports itself by.
     */
    private static String blockNameOf(JsonObject entry) {
        JsonElement block = entry.get("block");
        String named = block == null ? null
            : block.isJsonPrimitive() ? block.getAsString()
            : block.isJsonObject() ? Json.text(block.getAsJsonObject(), "name", null) : null;
        return named == null ? null : AddonBlocks.identifierOf(named);
    }

    /** Starts celebrating a kill its `celebration_targets` count, and answers whether it did. */
    final boolean celebrateTheHunt(LivingEntity quarry) {
        JsonObject hunt = mob.components().live("minecraft:celebrate_hunt");
        if (hunt == null || quarry == mob) return false;

        Filter celebrated = Filter.parse(hunt.get("celebration_targets"));
        if (!celebrated.matches(new Filter.Context(mob, quarry, quarry))) return false;

        celebrateUntilTick = mob.tickCount + Goals.ticks(hunt, "duration", 4);
        nextCheerAt = mob.tickCount;
        ServerSession.stateOf(mob).setProperty(mob.getUUID(), "is_celebrating", true);
        return true;
    }

    /**
     * Cheers for as long as the hunt's celebration lasts, at once and then again after each wait
     * `sound_interval` spans, and stops cheering when it is over. Mojang documents an interval of
     * nothing where the pack states none, which would cheer every tick, so an unstated interval waits
     * a second.
     */
    final void celebrateTheKill() {
        if (celebrateUntilTick < 0) return;

        if (mob.tickCount >= celebrateUntilTick) {
            celebrateUntilTick = -1;
            ServerSession.stateOf(mob).setProperty(mob.getUUID(), "is_celebrating", false);
            return;
        }
        if (mob.tickCount < nextCheerAt) return;

        JsonObject hunt = mob.components().live("minecraft:celebrate_hunt");
        nextCheerAt = mob.tickCount + Math.max(1, Goals.span(hunt, "sound_interval", 1, 1).roll(mob.getRandom()));
        mob.playSound(AddonEntity.sound(Json.text(hunt, "celebrate_sound", null), SoundEvents.VILLAGER_CELEBRATE),
            mob.getSoundVolume(), mob.getVoicePitch());
    }

    /** Fires whatever the entity's `minecraft:block_sensor` names for a block broken in its range. */
    final void brokenBlock(BlockPos broken, String name) {
        if (!mob.components().has("minecraft:block_sensor")) return;

        double radius = mob.components().number("minecraft:block_sensor", "sensor_radius", 16);
        if (mob.blockPosition().distSqr(broken) > radius * radius) return;

        mob.components().list("minecraft:block_sensor", "on_break").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .filter(entry -> Json.list(entry, "block_list").stream()
                .filter(JsonElement::isJsonPrimitive)
                .map(JsonElement::getAsString)
                .anyMatch(listedName -> AddonBlocks.identifierOf(listedName).equals(name)))
            .forEach(entry -> mob.fire(Goals.event(entry, "on_block_broken")));
    }

    /**
     * Fires what `minecraft:on_equipment_changed` names as a slot is filled or emptied.
     *
     * Bedrock raises this from the equipping itself, which on Java is every path that writes a slot,
     * so the slots the pack listed are compared against what was in them last tick instead.
     */
    final void equipmentChanging() {
        if (!mob.components().has("minecraft:on_equipment_changed")) return;

        for (JsonElement element : mob.components().list("minecraft:on_equipment_changed", "slots")) {
            if (!element.isJsonObject()) continue;

            JsonObject slot = element.getAsJsonObject();
            EquipmentSlot where = BedrockSlot.javaOf(Json.text(slot, "slot", null), BedrockSlot.Vocabulary.COMMAND);
            if (where == null) continue;

            ItemStack now = mob.getItemBySlot(where);
            ItemStack was = wornLastTick.put(where, now.copy());
            if (was == null || ItemStack.isSameItem(was, now)) continue;

            mob.fire(Json.text(slot, now.isEmpty() ? "on_unequip" : "on_equip", null));
        }
    }

    /** `minecraft:on_ignite` names what a pack does about its entity being set alight. */
    final void catchingFire() {
        boolean alight = mob.getRemainingFireTicks() > 0;
        boolean caught = alight && !wasAlight;
        wasAlight = alight;
        if (caught) mob.fire(mob.components().text("minecraft:on_ignite", "event"));
    }

    /**
     * `minecraft:on_start_takeoff` and `minecraft:on_start_landing` are the two edges of a flight.
     *
     * Bedrock raises them from its own flying navigation, which a pack's entity reaches only when it
     * asked for one. Whether the entity is standing on something is the same question either way.
     */
    final void leavingTheGround() {
        boolean grounded = mob.onGround();
        if (grounded == wasOnGround) return;

        wasOnGround = grounded;
        mob.fire(mob.components().text(grounded ? "minecraft:on_start_landing" : "minecraft:on_start_takeoff",
            "event"));
    }
}
