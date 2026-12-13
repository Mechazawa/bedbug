package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockSlot;
import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.registry.AddonItems;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Arrays;

/**
 * The `domain` options of a filter that name several slots, read back off the game's own mobs, a
 * player and an add-on entity. The mobs are made and never added to the level, since a filter reads
 * only what they hold.
 */
public final class EquipmentDomainGameTests {
    private static final int BACKPACK_SLOT = 20;

    private static Filter.Context alone(Entity self) {
        return new Filter.Context(self, null, null, null);
    }

    private static boolean holds(Filter.Context context, String test, String subject, String domain,
        String operator, String value) {
        JsonObject written = new JsonObject();
        written.addProperty("test", test);
        written.addProperty("subject", subject);
        if (domain != null) written.addProperty("domain", domain);
        if (operator != null) written.addProperty("operator", operator);
        written.addProperty("value", value);
        return Filter.parse(written).matches(context);
    }

    private static boolean has(Entity self, String domain, String item) {
        return holds(alone(self), "has_equipment", "self", domain, null, item);
    }

    private static LivingEntity mob(GameTestHelper helper, String identifier) {
        return (LivingEntity) Platform.createMob(AddonEntities.typeOf(identifier), helper.getLevel());
    }

    /** `hand` is both hands, and one test of a damaged item asks the slot that holds the item. */
    @GameTest()
    public void aHandDomainReadsBothHands(GameTestHelper helper) {
        LivingEntity zombie = mob(helper, "minecraft:zombie");
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
        zombie.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHEARS));

        helper.assertTrue(has(zombie, "hand", "shears"), "The hands do not hold the off hand's shears.");
        helper.assertTrue(has(zombie, "hand", "iron_axe"), "The hands do not hold the main hand's axe.");
        helper.assertTrue(!has(zombie, "main_hand", "shears"), "The main hand holds the off hand's shears.");
        helper.assertTrue(!has(zombie, "armor", "shears"), "The armour holds the off hand's shears.");
        helper.assertTrue(!has(zombie, "inventory", "shears"), "A zombie's inventory holds its off hand's shears.");
        helper.assertTrue(has(zombie, "interaction_hand", "iron_axe") && !has(zombie, "interaction_hand", "shears"),
            "With no interaction, the interaction hand is not the main hand.");
        helper.assertTrue(holds(alone(zombie), "has_equipment_tag", "self", "hand", null, "minecraft:is_axe"),
            "The hands hold no axe by its tag.");
        helper.assertTrue(!holds(alone(zombie), "has_equipment", "self", "hand", "not", "shears"),
            "A zombie holding shears passes a test for hands without them.");
        helper.assertTrue(holds(alone(zombie), "has_equipment", "self", "hand", "!=", "wheat"),
            "A zombie holding no wheat fails a test for hands without it.");

        helper.assertTrue(!holds(alone(zombie), "has_damaged_equipment", "self", "hand", null, "shears"),
            "Whole shears count as damaged.");
        zombie.getItemBySlot(EquipmentSlot.MAINHAND).setDamageValue(1);
        helper.assertTrue(!holds(alone(zombie), "has_damaged_equipment", "self", "hand", null, "shears"),
            "A damaged axe makes the shears beside it damaged.");
        zombie.getItemBySlot(EquipmentSlot.OFFHAND).setDamageValue(1);
        helper.assertTrue(holds(alone(zombie), "has_damaged_equipment", "self", "hand", null, "shears"),
            "Damaged shears in the off hand are not damaged equipment of the hands.");
        helper.succeed();
    }

    /** `armor` is the four humanoid slots and the body slot, where a wolf wears its armour. */
    @GameTest()
    public void anArmourDomainReadsEveryWornSlot(GameTestHelper helper) {
        LivingEntity zombie = mob(helper, "minecraft:zombie");
        helper.assertTrue(holds(alone(zombie), "all_slots_empty", "self", null, null, "armor"),
            "A bare zombie's armour is not all empty.");
        zombie.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));

        helper.assertTrue(has(zombie, "armor", "leather_boots"), "The armour does not hold the boots.");
        helper.assertTrue(has(zombie, null, "leather_boots"), "No domain, which is any, does not hold the boots.");
        helper.assertTrue(!has(zombie, "hand", "leather_boots"), "The hands hold the boots.");
        helper.assertTrue(!has(zombie, "head", "leather_boots"), "The head holds the boots.");
        helper.assertTrue(!holds(alone(zombie), "has_equipment", "self", "armor", "not", "leather_boots"),
            "A zombie in boots passes a test for armour without them.");
        helper.assertTrue(!holds(alone(zombie), "all_slots_empty", "self", null, null, "armor"),
            "A zombie in boots has armour that is all empty.");

        zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        zombie.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.LEATHER_CHESTPLATE));
        zombie.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.LEATHER_LEGGINGS));
        helper.assertTrue(!holds(alone(zombie), "any_slot_empty", "self", null, null, "armor"),
            "A zombie in full armour has an empty armour slot, though it has no body slot.");
        helper.assertTrue(!has(zombie, "armor", ""), "A zombie in full armour holds nothing in an armour slot.");

        EquipmentSlot body = BedrockSlot.javaOf("body", BedrockSlot.Vocabulary.FILTER);
        if (body != null) {
            LivingEntity wolf = mob(helper, "minecraft:wolf");
            helper.assertTrue(holds(alone(wolf), "any_slot_empty", "self", null, null, "armor"),
                "A wolf with no armour has no empty armour slot.");
            helper.assertTrue(!has(mob(helper, "minecraft:villager"), "body", ""),
                "A villager has an empty body slot.");
            ItemStack armour = new ItemStack(AddonItems.named("minecraft:wolf_armor"));
            wolf.setItemSlot(body, armour);
            helper.assertTrue(has(wolf, "armor", "wolf_armor"), "The armour does not hold a wolf's body armour.");
            helper.assertTrue(!holds(alone(wolf), "has_damaged_equipment", "self", "armor", null, "wolf_armor"),
                "Whole wolf armour counts as damaged.");
            armour.setDamageValue(1);
            helper.assertTrue(holds(alone(wolf), "has_damaged_equipment", "self", "armor", null, "wolf_armor"),
                "Damaged wolf armour is not damaged equipment of the armour.");
        }
        helper.succeed();
    }

    /**
     * `inventory` is a mob's own container beside its saddle and body slots, which is where Java
     * keeps what a Bedrock horse keeps in its inventory, and a player's 36 slots.
     */
    @GameTest()
    public void anInventoryDomainReadsWhatAnEntityCarries(GameTestHelper helper) {
        LivingEntity villager = mob(helper, "minecraft:villager");
        ((InventoryCarrier) villager).getInventory().addItem(new ItemStack(Items.WHEAT));
        helper.assertTrue(has(villager, "inventory", "wheat"), "A villager's inventory does not hold its wheat.");
        helper.assertTrue(has(villager, "any", "wheat"), "Any place on a villager does not hold its wheat.");
        helper.assertTrue(!has(villager, "hand", "wheat"), "A villager's hands hold the wheat it carries.");
        helper.assertTrue(!holds(alone(villager), "has_equipment", "self", "inventory", "not", "wheat"),
            "A villager carrying wheat passes a test for an inventory without it.");

        Arrays.stream(EquipmentSlot.values()).filter(slot -> slot.name().equals("SADDLE")).forEach(saddle -> {
            LivingEntity horse = mob(helper, "minecraft:horse");
            helper.assertTrue(holds(alone(horse), "has_equipment", "self", "inventory", "not", "saddle"),
                "A bare horse fails a test for an inventory without a saddle.");
            horse.setItemSlot(saddle, new ItemStack(Items.SADDLE));
            helper.assertTrue(has(horse, "inventory", "saddle"), "A horse's inventory does not hold its saddle.");
            helper.assertTrue(!has(horse, "armor", "saddle"), "A horse's armour holds its saddle.");
            horse.setItemSlot(EquipmentSlot.valueOf("BODY"), new ItemStack(Items.IRON_HORSE_ARMOR));
            helper.assertTrue(has(horse, "inventory", "iron_horse_armor") && has(horse, "armor", "iron_horse_armor"),
                "A horse's armour is not in its inventory and its armour both.");
        });

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.getInventory().setItem(BACKPACK_SLOT, new ItemStack(Items.WHEAT));
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        helper.assertTrue(has(player, "inventory", "wheat"), "A player's inventory does not hold its wheat.");
        helper.assertTrue(!has(player, "inventory", "iron_helmet"), "A player's inventory holds the helmet worn.");
        helper.assertTrue(has(player, "any", "iron_helmet") && has(player, "any", "wheat"),
            "Any place on a player does not hold what is worn and what is carried.");
        player.discard();

        AddonEntity packer = BehaviourGameTests.spawn(helper, "tp:packer", new BlockPos(2, 0, 2));
        if (packer != null) {
            at.ioexception.mcaddon.server.EntityEvents.trigger(packer, "tp:packer_chest", null,
                at.ioexception.mcaddon.server.ServerHooks.state());
            packer.stock().slots().setItem(0, new ItemStack(Items.APPLE));
            helper.assertTrue(has(packer, "inventory", "apple"),
                "An add-on entity's inventory does not hold its apple.");
            helper.assertTrue(!has(packer, "hand", "apple"), "An add-on entity's hands hold the apple it carries.");
        }
        helper.succeed();
    }

    /**
     * While a player uses a hand on an entity, that hand alone is the player's `interaction_hand`
     * and `hand`. The entity asked keeps both of its own hands.
     */
    @GameTest()
    public void anInteractionsHandStandsForTheHandsOfWhoInteracts(GameTestHelper helper) {
        LivingEntity zombie = mob(helper, "minecraft:zombie");
        zombie.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.WHEAT));
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHEARS));

        Filter.Context main = Filter.Context.ofInteraction(zombie, player, InteractionHand.MAIN_HAND, null);
        Filter.Context off = Filter.Context.ofInteraction(zombie, player, InteractionHand.OFF_HAND, null);
        Filter.Context none = new Filter.Context(zombie, player, null, null);
        for (String domain : new String[] {"interaction_hand", "hand", "any"}) {
            helper.assertTrue(holds(off, "has_equipment", "other", domain, null, "shears"),
                "Used with the off hand, " + domain + " does not hold the off hand's shears.");
            helper.assertTrue(!holds(main, "has_equipment", "other", domain, null, "shears"),
                "Used with the main hand, " + domain + " holds the off hand's shears.");
        }
        helper.assertTrue(holds(none, "has_equipment", "other", "hand", null, "shears"),
            "With no interaction, a player's hands do not hold the off hand's shears.");
        helper.assertTrue(!holds(none, "has_equipment", "other", "interaction_hand", null, "shears"),
            "With no interaction, the interaction hand is the off hand.");
        helper.assertTrue(holds(main, "has_equipment", "self", "hand", null, "wheat"),
            "The entity used loses its off hand to the hand that used it.");
        player.discard();
        helper.succeed();
    }

    /** An empty `value` names an empty slot, so over several slots it asks for one that is empty. */
    @GameTest()
    public void anEmptyValueAsksForAnEmptySlot(GameTestHelper helper) {
        LivingEntity zombie = mob(helper, "minecraft:zombie");
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
        helper.assertTrue(has(zombie, "hand", ""), "A zombie with an empty off hand has no empty hand.");
        helper.assertTrue(!has(zombie, "main_hand", ""), "A full main hand is empty.");

        zombie.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHEARS));
        helper.assertTrue(!has(zombie, "hand", ""), "A zombie with both hands full has an empty hand.");
        helper.assertTrue(has(zombie, "armor", ""), "A zombie with no armour has no empty armour slot.");
        helper.succeed();
    }

    /** Mojang documents `has_same_equipment_in_slot_as` for one slot, so several slots answer false. */
    @GameTest()
    public void theSameEquipmentIsAskedOfOneSlotOnly(GameTestHelper helper) {
        LivingEntity caller = mob(helper, "minecraft:zombie");
        LivingEntity other = mob(helper, "minecraft:zombie");
        caller.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
        other.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_AXE));
        Filter.Context context = new Filter.Context(caller, other, null, null);

        helper.assertTrue(holds(context, "has_same_equipment_in_slot_as", "other", "main_hand", null, "true"),
            "Two zombies holding an axe do not hold the same item in the main hand.");
        for (String domain : new String[] {"any", "hand", "armor", "inventory", "interaction_hand"}) {
            helper.assertTrue(!holds(context, "has_same_equipment_in_slot_as", "other", domain, null, "true"),
                "Two zombies hold the same item in " + domain + ", which is no one slot.");
        }
        helper.succeed();
    }
}
