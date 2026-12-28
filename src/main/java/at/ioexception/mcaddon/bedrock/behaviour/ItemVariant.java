package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.convert.Names;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The part of a Bedrock data value that Java keeps inside the stack as a component.
 *
 * {@link DataValues} settles the ids Java split into one item per value. A potion, a tipped arrow,
 * a suspicious stew and a goat horn stay one item in Java, and the number says which potion or
 * effect or call the stack holds, so the number becomes a component here. A spawn egg is the other
 * kind: Java has one item per mob, so its number is a family in {@link DataValues}.
 *
 * Bedrock reads an id with no number as data value zero, which for a potion is the water bottle.
 * Java reads a bare potion as the uncraftable one, so the water bottle is a variant too.
 */
public record ItemVariant(JsonObject components, String potion) {

    private static final Set<String> POTION_ITEMS = Set.of("potion", "splash_potion", "lingering_potion");

    /**
     * Each Bedrock potion data value and the Java potion it is, from the Minecraft Wiki's table of
     * Bedrock potion data values. A blank is a value Java has no potion for, such as the long mundane
     * potion. Thirty-six, the potion of decay, is a wither effect and is built as one.
     */
    static final List<String> POTIONS = List.of("water", "mundane", "", "thick", "awkward",
        "night_vision", "long_night_vision", "invisibility", "long_invisibility", "leaping",
        "long_leaping", "strong_leaping", "fire_resistance", "long_fire_resistance", "swiftness",
        "long_swiftness", "strong_swiftness", "slowness", "long_slowness", "water_breathing",
        "long_water_breathing", "healing", "strong_healing", "harming", "strong_harming", "poison",
        "long_poison", "strong_poison", "regeneration", "long_regeneration", "strong_regeneration",
        "strength", "long_strength", "strong_strength", "weakness", "long_weakness", "decay",
        "turtle_master", "long_turtle_master", "strong_turtle_master", "slow_falling",
        "long_slow_falling", "strong_slowness", "wind_charged", "weaving", "oozing", "infested");

    private static final int DECAY = POTIONS.indexOf("decay");

    /** Forty seconds of wither, which the wiki gives for the potion of decay. */
    private static final int DECAY_TICKS = 800;

    /**
     * The effect each suspicious stew data value stands for and how long it lasts by default, in
     * seconds. Bedrock's `set_stew_effect` ids and the stew's own data values are one numbering.
     * A pack stating no duration gets the one the stew made from that flower carries, floored at a
     * second because the Java loot function counts in whole seconds.
     */
    static final List<Map.Entry<String, Integer>> STEW_EFFECTS = List.of(
        Map.entry("night_vision", 5), Map.entry("jump_boost", 5), Map.entry("weakness", 7),
        Map.entry("blindness", 11), Map.entry("poison", 11), Map.entry("saturation", 1),
        Map.entry("saturation", 1), Map.entry("fire_resistance", 3), Map.entry("regeneration", 7),
        Map.entry("wither", 7), Map.entry("night_vision", 5), Map.entry("blindness", 11),
        Map.entry("nausea", 7));

    /** Bedrock's eight goat horn calls in data value order, which are Java's instruments. */
    static final List<String> INSTRUMENTS = List.of("ponder_goat_horn", "sing_goat_horn",
        "seek_goat_horn", "feel_goat_horn", "admire_goat_horn", "call_goat_horn", "yearn_goat_horn",
        "dream_goat_horn");

    /** Bedrock's arrows with a data value are tipped, and the value is the potion's plus one. */
    private static final int LAST_TIPPED_ARROW = POTIONS.size();

    /** Whether Java keeps this id's variant in a component of the stack. */
    public static boolean keeps(String bedrock) {
        String name = name(bedrock);
        return name != null && (POTION_ITEMS.contains(name) || name.equals("arrow")
            || name.equals("tipped_arrow") || name.equals("suspicious_stew") || name.equals("goat_horn"));
    }

    /**
     * The Java item an arrow with a data value is, or null where the id keeps its own item.
     *
     * Bedrock's one `arrow` is the plain arrow at zero and a tipped arrow at any value past it.
     */
    public static String item(String bedrock, int data) {
        return "arrow".equals(name(bedrock)) && data >= 1 && data <= LAST_TIPPED_ARROW
            ? "minecraft:tipped_arrow" : null;
    }

    /** The variant a Bedrock id and data value name, or null where Java holds none for the pair. */
    public static ItemVariant tryFrom(String bedrock, int data) {
        String name = name(bedrock);
        if (name == null) return null;

        return switch (name) {
            case "potion", "splash_potion", "lingering_potion" -> potion(data);
            case "arrow", "tipped_arrow" -> potion(data - 1);
            case "suspicious_stew" -> stew(data);
            case "goat_horn" -> data >= 0 && data < INSTRUMENTS.size()
                ? single("minecraft:instrument", new JsonPrimitive("minecraft:" + INSTRUMENTS.get(data)))
                : null;
            default -> null;
        };
    }

    private static String name(String bedrock) {
        String name = Names.vanilla(bedrock);
        return name == null ? null : name.toLowerCase(Locale.ROOT);
    }

    private static ItemVariant single(String component, com.google.gson.JsonElement value) {
        JsonObject components = new JsonObject();
        components.add(component, value);
        return new ItemVariant(components, null);
    }

    private static ItemVariant potion(int data) {
        if (data < 0 || data >= POTIONS.size()) return null;

        JsonObject contents = new JsonObject();
        if (data == DECAY) {
            JsonObject wither = new JsonObject();
            wither.addProperty("id", "minecraft:wither");
            wither.addProperty("duration", DECAY_TICKS);
            wither.addProperty("amplifier", 0);
            JsonArray effects = new JsonArray();
            effects.add(wither);
            contents.add("custom_effects", effects);
            return new ItemVariant(wrap("minecraft:potion_contents", contents), null);
        }

        String id = POTIONS.get(data);
        if (id.isEmpty()) return null;

        contents.addProperty("potion", "minecraft:" + id);
        return new ItemVariant(wrap("minecraft:potion_contents", contents), "minecraft:" + id);
    }

    private static ItemVariant stew(int data) {
        if (data < 0 || data >= STEW_EFFECTS.size()) return null;

        Map.Entry<String, Integer> known = STEW_EFFECTS.get(data);
        JsonObject effect = new JsonObject();
        effect.addProperty("id", "minecraft:" + known.getKey());
        effect.addProperty("duration", known.getValue() * 20);
        JsonArray effects = new JsonArray();
        effects.add(effect);
        return single("minecraft:suspicious_stew_effects", effects);
    }

    private static JsonObject wrap(String component, JsonObject value) {
        JsonObject components = new JsonObject();
        components.add(component, value);
        return components;
    }

    /**
     * The loot function that gives a stack this variant: the dedicated potion function where one
     * potion says it all, and a component write otherwise.
     */
    public JsonObject lootFunction() {
        if (potion != null) {
            JsonObject function = JavaLoot.function("minecraft:set_potion");
            function.addProperty("id", potion);
            return function;
        }
        JsonObject function = JavaLoot.function("minecraft:set_components");
        function.add("components", components);
        return function;
    }

    /** The item arguments Java's commands take after an item id, `[component=value]`. */
    public String suffix() {
        StringBuilder written = new StringBuilder("[");
        for (Map.Entry<String, com.google.gson.JsonElement> entry : components.entrySet()) {
            if (written.length() > 1) written.append(',');
            written.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return written.append(']').toString();
    }

    /** The stack of this item holding the variant, or the plain stack where the game refuses it. */
    public ItemStack stack(Item item, int count, RegistryAccess registries) {
        JsonObject stack = new JsonObject();
        stack.addProperty("id", net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString());
        stack.addProperty("count", count);
        stack.add("components", components);
        return ItemStack.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), stack)
            .result().orElseGet(() -> new ItemStack(item, count));
    }
}
