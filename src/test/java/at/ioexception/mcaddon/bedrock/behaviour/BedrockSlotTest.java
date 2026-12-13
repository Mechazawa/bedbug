package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockSlot.Vocabulary;
import at.ioexception.mcaddon.pack.GapReport;
import net.minecraft.world.entity.EquipmentSlot;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every spelling of an equipment slot Mojang's material uses, read in the place that uses it.
 *
 * The names are those of the command metadata's `EntityEquipmentSlot`, the `EquipmentSlot` JSON
 * schema, the `has_equipment` filter's `domain` options, the Molang query documentation and the
 * script API's `EquipmentSlot`.
 */
class BedrockSlotTest {

    @Test
    void readsTheNamesReplaceitemTakes() {
        Map.of(
            "slot.weapon.mainhand", EquipmentSlot.MAINHAND,
            "slot.weapon.offhand", EquipmentSlot.OFFHAND,
            "slot.armor.head", EquipmentSlot.HEAD,
            "slot.armor.chest", EquipmentSlot.CHEST,
            "slot.armor.legs", EquipmentSlot.LEGS,
            "slot.armor.feet", EquipmentSlot.FEET,
            "slot.armor.body", EquipmentSlot.BODY
        ).forEach((written, java) -> assertSame(java, BedrockSlot.javaOf(written, Vocabulary.COMMAND), written));
    }

    /** `minecraft:entity_armor_equipment_slot_mapping` documents this name as its default before 1.21.10. */
    @Test
    void readsTheOlderTorsoAsTheChest() {
        assertSame(BedrockSlot.CHEST, BedrockSlot.tryFrom("slot.armor.torso", Vocabulary.COMMAND));
    }

    @Test
    void readsWhatContextItemSlotAnswers() {
        Map.of(
            "main_hand", BedrockSlot.MAINHAND,
            "off_hand", BedrockSlot.OFFHAND,
            "head", BedrockSlot.HEAD,
            "chest", BedrockSlot.CHEST,
            "legs", BedrockSlot.LEGS,
            "feet", BedrockSlot.FEET
        ).forEach((written, slot) -> assertSame(slot, BedrockSlot.tryFrom(written, Vocabulary.ITEM_SLOT), written));
    }

    @Test
    void readsAFiltersSingleSlotDomains() {
        Map.of(
            "main_hand", EquipmentSlot.MAINHAND,
            "head", EquipmentSlot.HEAD,
            "torso", EquipmentSlot.CHEST,
            "leg", EquipmentSlot.LEGS,
            "feet", EquipmentSlot.FEET,
            "body", EquipmentSlot.BODY
        ).forEach((written, java) -> assertSame(java, BedrockSlot.javaOf(written, Vocabulary.FILTER), written));
    }

    @Test
    void readsTheScriptEnum() {
        Map.of(
            "Mainhand", EquipmentSlot.MAINHAND,
            "Offhand", EquipmentSlot.OFFHAND,
            "Head", EquipmentSlot.HEAD,
            "Chest", EquipmentSlot.CHEST,
            "Legs", EquipmentSlot.LEGS,
            "Feet", EquipmentSlot.FEET,
            "Body", EquipmentSlot.BODY
        ).forEach((written, java) -> assertSame(java, BedrockSlot.javaOf(written, Vocabulary.SCRIPT), written));
    }

    @Test
    void readsANameWithoutRegardToCase() {
        assertSame(BedrockSlot.HEAD, BedrockSlot.tryFrom("Slot.Armor.Head", Vocabulary.COMMAND));
        assertSame(BedrockSlot.MAINHAND, BedrockSlot.tryFrom("mainhand", Vocabulary.SCRIPT));
    }

    /** A filter's chest is `torso` and a script's is `Chest`, and neither place takes the other's word. */
    @Test
    void keepsEachPlaceToItsOwnSpelling() {
        assertNull(BedrockSlot.tryFrom("chest", Vocabulary.FILTER));
        assertNull(BedrockSlot.tryFrom("torso", Vocabulary.ITEM_SLOT));
        assertNull(BedrockSlot.tryFrom("slot.armor.head", Vocabulary.SCRIPT));
        assertNull(BedrockSlot.tryFrom("head", Vocabulary.COMMAND));
    }

    @Test
    void readsANameInTheFirstVocabularyThatHasIt() {
        assertSame(BedrockSlot.OFFHAND, BedrockSlot.tryFrom("off_hand", Vocabulary.COMMAND, Vocabulary.ITEM_SLOT));
        assertSame(BedrockSlot.OFFHAND,
            BedrockSlot.tryFrom("slot.weapon.offhand", Vocabulary.COMMAND, Vocabulary.ITEM_SLOT));
    }

    @Test
    void namesAnUnknownSlotAmongTheAnswersAndReadsNoSlot() {
        GapReport report = new GapReport();

        assertNull(report.during(() -> BedrockSlot.tryFrom("slot.armor.elbow", Vocabulary.COMMAND)));

        assertTrue(report.answers().contains("    slot slot.armor.elbow x1"), report.answers().toString());
        assertTrue(report.gaps().isEmpty(), report.gaps().toString());
    }

    @Test
    void readsNoSlotFromAnAbsentNameAndNamesNothing() {
        GapReport report = new GapReport();

        report.during(() -> {
            assertNull(BedrockSlot.tryFrom(null, Vocabulary.COMMAND));
            assertNull(BedrockSlot.tryFrom("", Vocabulary.COMMAND));
        });

        assertTrue(report.isEmpty());
    }

    /** `q.is_item_name_any('slot.hotbar', 0, ...)` names a place Bedrock has, which is not one of these slots. */
    @Test
    void readsNoSlotFromAPlaceHoldingSeveralItemsAndNamesNothing() {
        GapReport report = new GapReport();

        assertNull(report.during(() -> BedrockSlot.tryFrom("slot.hotbar", Vocabulary.COMMAND)));

        assertTrue(report.isEmpty());
    }

    @Test
    void namesTheBoneAndTheItemSlotOfAJavaSlot() {
        assertEquals("rightitem", BedrockSlot.MAINHAND.bone());
        assertEquals("helmet", BedrockSlot.HEAD.bone());
        assertEquals("off_hand", BedrockSlot.itemSlotOf(EquipmentSlot.OFFHAND));
        assertEquals("", BedrockSlot.itemSlotOf(EquipmentSlot.BODY));
    }
}
