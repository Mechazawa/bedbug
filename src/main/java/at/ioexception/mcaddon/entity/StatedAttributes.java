package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.ServerEntityDefinition;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The attributes an add-on entity's components state.
 *
 * Bedrock states these as components on the entity and Java as attributes on the type, so the top
 * level's numbers are the type's, and a group stating one sets it on the entity.
 */
public final class StatedAttributes {
    /** A component that states an attribute, and the field holding the attribute's value. */
    private record Stated(Holder<Attribute> attribute, String component, String field) { }

    private static final List<Stated> STATED = List.of(
        new Stated(Attributes.MAX_HEALTH, "minecraft:health", "max"),
        new Stated(Attributes.MOVEMENT_SPEED, "minecraft:movement", "value"),
        new Stated(Attributes.FOLLOW_RANGE, "minecraft:follow_range", "value"),
        new Stated(Attributes.KNOCKBACK_RESISTANCE, "minecraft:knockback_resistance", "value"),
        new Stated(Attributes.LUCK, "minecraft:luck", "value"),
        new Stated(Attributes.FLYING_SPEED, "minecraft:flying_speed", "value"),
        new Stated(Attributes.JUMP_STRENGTH, "minecraft:horse.jump_strength", "value"));

    /** The components whose `max` is the most their attribute comes to, modifiers and effects included. */
    private static final Map<Holder<Attribute>, String> CEILINGS =
        Map.of(Attributes.MOVEMENT_SPEED, "minecraft:movement",
            Attributes.FOLLOW_RANGE, "minecraft:follow_range",
            Attributes.KNOCKBACK_RESISTANCE, "minecraft:knockback_resistance");

    private final AddonEntity owner;
    /** The component body each stated attribute was last set from. */
    private final Map<String, JsonObject> held = new HashMap<>();

    StatedAttributes(AddonEntity owner) {
        this.owner = owner;
    }

    /** The attributes a pack's components describe, which Java fixes when the type is registered. */
    public static AttributeSupplier.Builder forType(ServerEntityDefinition definition) {
        EntityComponents type = new EntityComponents(definition);
        AttributeSupplier.Builder built = PathfinderMob.createMobAttributes()
            .add(Attributes.MAX_HEALTH, definition.maxHealth())
            .add(Attributes.MOVEMENT_SPEED, definition.movementSpeed())
            .add(Attributes.FOLLOW_RANGE, type.number("minecraft:follow_range", "value", 16))
            .add(Attributes.KNOCKBACK_RESISTANCE, type.number("minecraft:knockback_resistance", "value", 0))
            .add(Attributes.ATTACK_DAMAGE, attackDamage(type))
            .add(Attributes.FLYING_SPEED, type.number("minecraft:flying_speed", "value", 0.4))
            .add(Attributes.LUCK, type.number("minecraft:luck", "value", 0))
            .add(Attributes.JUMP_STRENGTH, type.number("minecraft:horse.jump_strength", "value", 0.42));

        // 26 moved how far food tempts a mob out of the goal and onto the mob itself, and a goal
        // reading an attribute the type never declared fails the tick it runs in.
        //? if >=26 {
        built = built.add(Attributes.TEMPT_RANGE, 10);
        //?}
        // From 1.21 how high a mob steps is an attribute; before that it is a field on the entity.
        //? if >=1.21 {
        built = built.add(Attributes.STEP_HEIGHT,
            type.number("minecraft:variable_max_auto_step", "base_value", 0.6));
        //?}
        return built;
    }

    /** The value Java works out for the attribute, held under the live component's `max`. */
    final double capped(Holder<Attribute> attribute, double value) {
        String component = CEILINGS.get(attribute);
        return component == null ? value
            : Math.min(value, owner.components().number(component, "max", Double.POSITIVE_INFINITY));
    }

    /**
     * How hard the entity hits, from either component Bedrock lets a pack say it with.
     *
     * `minecraft:attack` writes the damage as a number or as a low and high pair, and a Java
     * attribute holds one number, so a range becomes its midpoint.
     */
    private static double attackDamage(EntityComponents carried) {
        JsonObject attack = carried.live("minecraft:attack");
        return attack == null ? carried.number("minecraft:attack_damage", "value", 1) : attackDamage(attack);
    }

    /** The one number `minecraft:attack` names, whichever of the two shapes a pack wrote it in. */
    private static double attackDamage(JsonObject attack) {
        JsonElement damage = attack.get("damage");
        if (damage != null && damage.isJsonArray() && damage.getAsJsonArray().size() >= 2) {
            return (Json.number(damage.getAsJsonArray().get(0), 1)
                + Json.number(damage.getAsJsonArray().get(1), 1)) / 2;
        }
        return Json.number(damage, 1);
    }

    /**
     * Sets each attribute whose component changed to what the live component states, and the attack
     * damage whenever it applies.
     *
     * Only a change sets a stated attribute, so a value breeding inherited or a range rolled stays
     * until a group brings or takes the component. With no live component the attribute takes the
     * type's value, which is the top level's or the default where the top level states none. A group
     * bringing `minecraft:health` sets the health to its `value`, as taming heals a wolf; any other
     * change of the ceiling only keeps the health under it. Without `apply` the bodies are only
     * recorded, which is how an entity read back from storage keeps the attributes saved with it.
     */
    final void refresh(boolean apply) {
        if (apply) {
            AttributeInstance damage = owner.getAttribute(Attributes.ATTACK_DAMAGE);
            if (damage != null) damage.setBaseValue(attackDamage(owner.components()));
        }

        AttributeSupplier type = null;
        for (Stated stated : STATED) {
            JsonObject live = owner.components().live(stated.component());
            if (held.containsKey(stated.component()) && held.get(stated.component()) == live) continue;
            held.put(stated.component(), live);

            AttributeInstance instance = owner.getAttribute(stated.attribute());
            if (!apply || instance == null) continue;
            if (type == null) type = forType(owner.definition()).build();
            double base = type.getBaseValue(stated.attribute());
            double ceiling = Json.number(live, stated.field(), Json.number(live, "value", base));
            instance.setBaseValue(stated.attribute() == Attributes.MAX_HEALTH ? Math.max(1, ceiling) : ceiling);

            if (stated.attribute() != Attributes.MAX_HEALTH) continue;
            boolean broughtByGroup = live != null && live != owner.components().topLevel(stated.component());
            owner.setHealth(broughtByGroup ? (float) Math.min(Json.number(live, "value", ceiling), owner.getMaxHealth())
                : Math.min(owner.getHealth(), owner.getMaxHealth()));
        }
    }
}
