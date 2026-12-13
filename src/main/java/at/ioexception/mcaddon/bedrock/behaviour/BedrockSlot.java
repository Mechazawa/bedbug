package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.pack.GapReport;
import net.minecraft.world.entity.EquipmentSlot;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Bedrock's equipment slots, against the Java slots that hold the same item.
 *
 * Bedrock spells one slot four ways, and each place a pack names a slot takes one of them: the
 * chest is `slot.armor.chest` to a command and a component, `chest` to `context.item_slot`, `torso`
 * to a filter's `domain` and `Chest` to a script. A {@link Vocabulary} is one of those spellings,
 * and a reader states which of them its place takes.
 */
public enum BedrockSlot {
    MAINHAND(EquipmentSlot.MAINHAND, "rightitem", "slot.weapon.mainhand", "main_hand", "main_hand", "Mainhand"),
    OFFHAND(EquipmentSlot.OFFHAND, "leftitem", "slot.weapon.offhand", "off_hand", null, "Offhand"),
    HEAD(EquipmentSlot.HEAD, "helmet", "slot.armor.head", "head", "head", "Head"),
    CHEST(EquipmentSlot.CHEST, "chestplate", "slot.armor.chest", "chest", "torso", "Chest"),
    LEGS(EquipmentSlot.LEGS, "leggings", "slot.armor.legs", "legs", "leg", "Legs"),
    //? if >=1.21 {
    BODY(EquipmentSlot.BODY, "", "slot.armor.body", null, "body", "Body"),
    //?}
    FEET(EquipmentSlot.FEET, "boots", "slot.armor.feet", "feet", "feet", "Feet");

    /** One of the spellings Bedrock gives its slots. */
    public enum Vocabulary {
        /**
         * The names `replaceitem` takes, which entity and item components, `hasitem` and the Molang
         * queries about a worn item take too. `slot.armor.torso` is the chest:
         * `minecraft:entity_armor_equipment_slot_mapping` documents it as its default before 1.21.10.
         */
        COMMAND(slot -> slot.command, Map.of("slot.armor.torso", CHEST)),
        /** What `context.item_slot` answers and the Molang hand queries take. */
        ITEM_SLOT(slot -> slot.itemSlot, Map.of()),
        /** The single slots among the options of a filter's `domain`. */
        FILTER(slot -> slot.filter, Map.of()),
        /** The values of the script API's `EquipmentSlot`. */
        SCRIPT(slot -> slot.script, Map.of());

        private final Function<BedrockSlot, String> spelling;
        private final Map<String, BedrockSlot> named = new HashMap<>();

        Vocabulary(Function<BedrockSlot, String> spelling, Map<String, BedrockSlot> older) {
            this.spelling = spelling;
            named.putAll(older);
            Arrays.stream(BedrockSlot.values())
                .filter(slot -> spelling.apply(slot) != null)
                .forEach(slot -> named.put(spelling.apply(slot).toLowerCase(Locale.ROOT), slot));
        }
    }

    /** The names `replaceitem` takes for a place holding several items: Bedrock's own, and no one slot. */
    private static final Set<String> SEVERAL_ITEMS = Set.of("slot.armor", "slot.hotbar", "slot.inventory",
        "slot.enderchest", "slot.saddle", "slot.chest", "slot.equippable", "slot.container");

    private final EquipmentSlot java;
    private final String bone;
    private final String command;
    private final String itemSlot;
    private final String filter;
    private final String script;

    BedrockSlot(EquipmentSlot java, String bone, String command, @Nullable String itemSlot,
        @Nullable String filter, String script) {
        this.java = java;
        this.bone = bone;
        this.command = command;
        this.itemSlot = itemSlot;
        this.filter = filter;
        this.script = script;
    }

    /**
     * The slot a pack wrote, read in the first of the vocabularies that has the name, without
     * regard to case.
     *
     * A name none of them has is no slot. It is listed among the pack's answers, as Bedrock logs a
     * content error for it. An absent or empty name, and one of `replaceitem`'s names for a place
     * holding several items, is no slot and is not listed.
     */
    public static @Nullable BedrockSlot tryFrom(@Nullable String written, Vocabulary... accepted) {
        if (written == null || written.isBlank()) return null;

        String name = written.toLowerCase(Locale.ROOT);
        for (Vocabulary vocabulary : accepted) {
            BedrockSlot found = vocabulary.named.get(name);
            if (found != null) return found;
        }

        if (!SEVERAL_ITEMS.contains(name)) GapReport.current().undeclared("slot " + written);
        return null;
    }

    /** {@link #tryFrom} as the Java slot. */
    public static @Nullable EquipmentSlot javaOf(@Nullable String written, Vocabulary... accepted) {
        BedrockSlot found = tryFrom(written, accepted);
        return found == null ? null : found.java;
    }

    /** What `context.item_slot` answers for an item worn in a Java slot, empty where Bedrock names none. */
    public static String itemSlotOf(EquipmentSlot worn) {
        return Arrays.stream(values())
            .filter(slot -> slot.java == worn && slot.itemSlot != null)
            .map(slot -> slot.itemSlot)
            .findFirst().orElse("");
    }

    public EquipmentSlot java() {
        return java;
    }

    /**
     * The bone `query.item_slot_to_bone_name` answers, in lower case, since Bedrock matches a bone
     * name without regard to case. Empty for the body slot, which no published geometry binds to.
     */
    public String bone() {
        return bone;
    }
}
