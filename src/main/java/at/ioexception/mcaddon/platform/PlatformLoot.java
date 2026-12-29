package at.ioexception.mcaddon.platform;

import at.ioexception.mcaddon.bedrock.behaviour.JavaLoot;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** The calls about recipes, loot tables, trades and enchantments whose spelling differs between versions. */
public final class PlatformLoot {
    private PlatformLoot() {
    }

    /** Whether a player's recipe book holds the recipe of this id. */
    public static boolean knowsRecipe(ServerPlayer player, Identifier recipe) {
        //? if >=1.21.2 {
        return player.getRecipeBook().contains(ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE,
            recipe));
        //?} else {
        /*return player.getRecipeBook().contains(recipe);
        *///?}
    }

    /**
     * One villager trade.
     *
     * What a trade costs became an `ItemCost` in 1.21, which carries the item and the count where a
     * stack used to.
     */
    public static net.minecraft.world.item.trading.MerchantOffer offer(net.minecraft.world.item.ItemStack costA,
        net.minecraft.world.item.ItemStack costB, net.minecraft.world.item.ItemStack result,
        int maxUses, int experience, float priceMultiplier) {
        //? if >=1.21 {
        return new net.minecraft.world.item.trading.MerchantOffer(
            new net.minecraft.world.item.trading.ItemCost(costA.getItem(), costA.getCount()),
            costB.isEmpty() ? java.util.Optional.empty()
                : java.util.Optional.of(new net.minecraft.world.item.trading.ItemCost(
                    costB.getItem(), costB.getCount())),
            result, maxUses, experience, priceMultiplier);
        //?} else {
        /*return new net.minecraft.world.item.trading.MerchantOffer(costA, costB, result, maxUses,
            experience, priceMultiplier);
        *///?}
    }

    /**
     * Enchants a stack the way a loot table or a trade asks for.
     *
     * 1.21 made enchantments data-driven, so what may be picked comes from the world's registries
     * and the treasure flag became a tag naming a choice; with no tag named, every enchantment the
     * game holds is on the list.
     */
    public static net.minecraft.world.item.ItemStack enchant(net.minecraft.util.RandomSource random,
        net.minecraft.world.item.ItemStack stack, int levels, boolean treasure,
        net.minecraft.core.RegistryAccess registries) {
        //? if >=1.21 {
        return EnchantmentHelper.enchantItem(random, stack, Math.max(1, levels), registries,
            java.util.Optional.empty());
        //?} else {
        /*return EnchantmentHelper.enchantItem(random, stack, Math.max(1, levels), treasure);
        *///?}
    }

    /**
     * Whether a data pack's directories carry their singular names.
     *
     * 1.21 renamed every one of them: `recipes`, `loot_tables`, `functions`, `advancements` and the
     * registry directories under `tags` all lost their plural. A file written under the other
     * spelling is read by nobody and reports nothing, so this is what decides where they go.
     */
    public static boolean singularDataDirectories() {
        //? if >=1.21 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /**
     * Whether a recipe's ingredient is written as a bare item id.
     *
     * 1.21.2 replaced the object that named one. Before that the id goes under an `item` key.
     */
    public static boolean bareRecipeIngredients() {
        //? if >=1.21.2 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /**
     * Whether dyeing an item is stated as a recipe naming it.
     *
     * Up to 1.21 anything in `#minecraft:dyeable` could be dyed and washed. 26 dropped that tag for
     * a `minecraft:crafting_dye` recipe per item, and kept a tag only for what a cauldron washes.
     */
    public static boolean dyeingIsARecipe() {
        //? if >=26 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /**
     * Whether brewing, furnace fuel and composting are written in a data pack.
     *
     * From 26.3 a brewing stand reads `minecraft:brewing` recipes, and an item burns or composts
     * by a component naming a `context_int_provider` entry. Before that the game builds all three
     * as lists in code.
     */
    public static boolean brewingFuelAndCompostAreData() {
        //? if >=26.3 {
        /*return true;
        *///?} else {
        return false;
        //?}
    }

    /**
     * What a crafting grid one square wide makes out of these stacks, by the recipes the data packs
     * loaded, or an empty stack when no recipe takes them.
     *
     * 1.21 replaced the container a recipe matched against with an input of its own, and 26 stopped
     * handing the registries to `assemble`.
     */
    public static net.minecraft.world.item.ItemStack crafted(ServerLevel level,
        List<net.minecraft.world.item.ItemStack> column) {
        net.minecraft.world.item.crafting.RecipeManager recipes = level.getServer().getRecipeManager();
        //? if >=26 {
        net.minecraft.world.item.crafting.CraftingInput input =
            net.minecraft.world.item.crafting.CraftingInput.of(1, column.size(), column);
        return recipes.getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level)
            .map(found -> found.value().assemble(input))
            .orElse(net.minecraft.world.item.ItemStack.EMPTY);
        //?} else if >=1.21 {
        /*net.minecraft.world.item.crafting.CraftingInput input =
            net.minecraft.world.item.crafting.CraftingInput.of(1, column.size(), column);
        return recipes.getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level)
            .map(found -> found.value().assemble(input, level.registryAccess()))
            .orElse(net.minecraft.world.item.ItemStack.EMPTY);
        *///?} else {
        /*net.minecraft.world.inventory.TransientCraftingContainer grid =
            new net.minecraft.world.inventory.TransientCraftingContainer(null, 1, column.size(),
                net.minecraft.core.NonNullList.of(net.minecraft.world.item.ItemStack.EMPTY,
                    column.toArray(new net.minecraft.world.item.ItemStack[0])));
        return recipes.getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, grid, level)
            .map(found -> found.assemble(grid, level.registryAccess()))
            .orElse(net.minecraft.world.item.ItemStack.EMPTY);
        *///?}
    }

    /**
     * What a recipe result names its item under.
     *
     * 1.21 renamed the field from `item` to `id`, a version before the ingredient changed shape.
     */
    public static String recipeResultKey() {
        //? if >=1.21 {
        return "id";
        //?} else {
        /*return "item";
        *///?}
    }

    /**
     * The result of a cooking or a stonecutting recipe, which those two state their own way.
     *
     * 1.20.1 names the item directly beside the recipe and puts a stonecutter's count beside it;
     * 1.21 gave both the same result object every other recipe type carries.
     */
    public static void simpleResult(com.google.gson.JsonObject json, String item, int count,
        com.google.gson.JsonObject components) {
        //? if >=1.21 {
        com.google.gson.JsonObject result = new com.google.gson.JsonObject();
        result.addProperty("id", item);
        result.addProperty("count", Math.max(1, count));
        if (components != null) result.add("components", components);
        json.add("result", result);
        //?} else {
        /*json.addProperty("result", item);
        if (count > 1) json.addProperty("count", count);
        *///?}
    }

    /** Whether a smithing trim recipe names its pattern, which 26 moved off the template item. */
    public static boolean trimRecipeNamesPattern() {
        //? if >=26 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /**
     * The loot function that raises a drop's count with the killer's looting level.
     *
     * 1.21 made enchantments data-driven and renamed the function with them, from one that meant
     * looting alone to one naming whichever enchantment it counts.
     */
    public static com.google.gson.JsonObject lootingCount(com.google.gson.JsonElement count,
        com.google.gson.JsonElement limit) {
        //? if >=1.21 {
        com.google.gson.JsonObject function = JavaLoot.function("minecraft:enchanted_count_increase");
        function.addProperty("enchantment", "minecraft:looting");
        //?} else {
        /*com.google.gson.JsonObject function = JavaLoot.function("minecraft:looting_enchant");
        *///?}
        function.add("count", count);
        if (limit != null) function.add("limit", limit);
        return function;
    }

    /**
     * Which enchantments `minecraft:enchant_with_levels` may pick from.
     *
     * 1.21 replaced the treasure flag with a tag naming the choice, and the tag it ships holds the
     * treasure enchantments alongside the rest, so asking for treasure and not asking for it reach
     * the same list there.
     */
    public static void enchantmentChoice(com.google.gson.JsonObject function, boolean treasure) {
        //? if >=1.21 {
        function.addProperty("options", "#minecraft:on_random_loot");
        //?} else {
        /*function.addProperty("treasure", treasure);
        *///?}
    }

    /**
     * A chance that rises with the killer's looting level, as the running version states one.
     *
     * 1.21 replaced the looting-only condition with one naming its enchantment and stating the
     * enchanted chance as a line through the level rather than as a multiplier.
     */
    public static com.google.gson.JsonObject lootingChance(double chance, double multiplier) {
        //? if >=1.21 {
        com.google.gson.JsonObject condition = JavaLoot.condition("minecraft:random_chance_with_enchanted_bonus");
        condition.addProperty("enchantment", "minecraft:looting");
        condition.addProperty("unenchanted_chance", chance);

        com.google.gson.JsonObject enchanted = new com.google.gson.JsonObject();
        enchanted.addProperty("type", "minecraft:linear");
        enchanted.addProperty("base", chance + multiplier);
        enchanted.addProperty("per_level_above_first", multiplier);
        condition.add("enchanted_chance", enchanted);
        //?} else {
        /*com.google.gson.JsonObject condition = JavaLoot.condition("minecraft:random_chance_with_looting");
        condition.addProperty("chance", chance);
        condition.addProperty("looting_multiplier", multiplier);
        *///?}
        return condition;
    }

    /**
     * What an entity predicate calls one of its own fields.
     *
     * 26 moved the fields of a predicate into a registry and gave each the namespace that goes with
     * it, and renamed the one naming an entity type along the way.
     */
    public static String entityPredicateKey(String field) {
        //? if >=26 {
        return "minecraft:" + field;
        //?} else {
        /*return "entity_type".equals(field) ? "type" : field;
        *///?}
    }

    /**
     * Whether the game ships a structure tag for every map a Bedrock loot table can ask for.
     *
     * 1.20.1 has three of them: the buried treasure, the woodland mansion and the ocean monument.
     * 1.21 added one per village, the jungle temple, the swamp hut and the trial chambers.
     */
    public static boolean everyExplorerMapTag() {
        //? if >=1.21 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /**
     * Whether the game ships the armour trim a pack names, material and pattern both.
     *
     * A trim pattern and a trim material are entries in registries a data pack writes into, and a
     * world holding such a pack is one the game calls experimental, so a pack may only name a trim
     * the game already has. 1.21 added the two trial chamber patterns and 26 added the resin
     * material; a pack naming one the running version has not is told rather than left with a table
     * the game refuses to parse.
     */
    public static boolean shipsTrim(String material, String pattern) {
        return TRIM_MATERIALS.contains(material) && TRIM_PATTERNS.contains(pattern)
            && !LATER_TRIMS.contains(material) && !LATER_TRIMS.contains(pattern);
    }

    /** The trim patterns the running version ships. */
    public static Set<String> trimPatterns() {
        Set<String> shipped = new java.util.TreeSet<>(TRIM_PATTERNS);
        shipped.removeAll(LATER_TRIMS);
        return shipped;
    }

    private static final Set<String> TRIM_PATTERNS = Set.of("bolt", "coast", "dune", "eye", "flow",
        "host", "raiser", "rib", "sentry", "shaper", "silence", "snout", "spire", "tide", "vex",
        "ward", "wayfinder", "wild");

    private static final Set<String> TRIM_MATERIALS = Set.of("amethyst", "copper", "diamond",
        "emerald", "gold", "iron", "lapis", "netherite", "quartz", "redstone", "resin");

    /** The trims a later version added, which the running one has no registry entry for. */
    private static final Set<String> LATER_TRIMS = Set.of(
        //? if >=26 {
        //?} else if >=1.21 {
        /*"resin"
        *///?} else {
        /*"resin", "bolt", "flow"
        *///?}
    );

    /**
     * The loot function that gives a drop an armour trim.
     *
     * 1.20.5 replaced the item's whole NBT tag with components, so what was one nested compound
     * under `Trim` became the `minecraft:trim` component set beside every other one.
     */
    public static com.google.gson.JsonObject armorTrim(String material, String pattern) {
        //? if >=1.21 {
        com.google.gson.JsonObject trim = new com.google.gson.JsonObject();
        trim.addProperty("material", "minecraft:" + material);
        trim.addProperty("pattern", "minecraft:" + pattern);

        com.google.gson.JsonObject components = new com.google.gson.JsonObject();
        components.add("minecraft:trim", trim);
        com.google.gson.JsonObject function = JavaLoot.function("minecraft:set_components");
        function.add("components", components);
        //?} else {
        /*com.google.gson.JsonObject function = JavaLoot.function("minecraft:set_nbt");
        function.addProperty("tag", "{Trim:{material:\"minecraft:" + material
            + "\",pattern:\"minecraft:" + pattern + "\"}}");
        *///?}
        return function;
    }

    /**
     * The map a trade hands over, pointing at the nearest structure the named tag holds.
     *
     * Empty when the world has none to point at, which is the answer Java's own cartographer gives
     * to the same question. The search is the one `minecraft:exploration_map` makes, with the radius,
     * the zoom and the skip flag that function defaults to: it reads saved chunk data and the
     * generator's own placement rule rather than generating terrain to look in, and it passes over a
     * structure whose chunk already references it, which is how Java keeps an explorer map off
     * somewhere the player has been.
     */
    public static net.minecraft.world.item.ItemStack explorerMap(
        net.minecraft.world.item.ItemStack stack, Entity trader, String tag) {
        if (!(trader.level() instanceof ServerLevel level)) return net.minecraft.world.item.ItemStack.EMPTY;

        at.ioexception.mcaddon.convert.Names.Identifier name =
            at.ioexception.mcaddon.convert.Names.split(tag, "minecraft");
        net.minecraft.core.BlockPos found = level.findNearestMapStructure(
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.STRUCTURE,
                Platform.id(name.namespace(), name.path())),
            trader.blockPosition(), MAP_SEARCH_CHUNKS, true);
        if (found == null) return net.minecraft.world.item.ItemStack.EMPTY;

        net.minecraft.world.item.ItemStack map = net.minecraft.world.item.MapItem.create(level,
            found.getX(), found.getZ(), (byte) 2, true, true);
        net.minecraft.world.item.MapItem.renderBiomePreviewMap(level, map);
        //? if >=1.21 {
        net.minecraft.world.level.saveddata.maps.MapItemSavedData.addTargetDecoration(map, found, "+",
            net.minecraft.world.level.saveddata.maps.MapDecorationTypes.RED_X);
        //?} else {
        /*net.minecraft.world.level.saveddata.maps.MapItemSavedData.addTargetDecoration(map, found, "+",
            net.minecraft.world.level.saveddata.maps.MapDecoration.Type.RED_X);
        *///?}
        map.setCount(Math.max(1, stack.getCount()));
        return map;
    }

    /** How far out a map looks, in chunks, which is the radius the loot function defaults to. */
    private static final int MAP_SEARCH_CHUNKS = 50;

    /**
     * Makes the stack an enchanted book carrying one enchantment a villager may trade, and answers
     * the level it landed on, which is what prices the trade. Zero when nothing could be picked.
     *
     * 1.21 made enchantments data-driven and named the tradeable ones in a tag of their own, where
     * 1.20.1 asks each enchantment whether it may be traded and writes a book's enchantment through
     * the item class rather than onto the stack.
     */
    public static int enchantBook(net.minecraft.util.RandomSource random,
        net.minecraft.world.item.ItemStack stack, net.minecraft.core.RegistryAccess registries) {
        //? if >=26 {
        net.minecraft.core.Registry<net.minecraft.world.item.enchantment.Enchantment> registry =
            registries.lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        //?} else {
        /*net.minecraft.core.Registry<net.minecraft.world.item.enchantment.Enchantment> registry =
            registries.registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        *///?}

        //? if >=1.21 {
        List<net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment>> tradeable =
            new java.util.ArrayList<>();
        registry.getTagOrEmpty(net.minecraft.tags.EnchantmentTags.TRADEABLE).forEach(tradeable::add);
        if (tradeable.isEmpty()) return 0;

        net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment> chosen =
            tradeable.get(random.nextInt(tradeable.size()));
        int level = levelWithin(random, chosen.value());
        stack.enchant(chosen, level);
        //?} else {
        /*List<net.minecraft.world.item.enchantment.Enchantment> tradeable = registry.stream()
            .filter(net.minecraft.world.item.enchantment.Enchantment::isTradeable).toList();
        if (tradeable.isEmpty()) return 0;

        net.minecraft.world.item.enchantment.Enchantment chosen =
            tradeable.get(random.nextInt(tradeable.size()));
        int level = levelWithin(random, chosen);
        net.minecraft.world.item.EnchantedBookItem.addEnchantment(stack,
            new net.minecraft.world.item.enchantment.EnchantmentInstance(chosen, level));
        *///?}
        return level;
    }

    /**
     * A book carrying one named enchantment at a stated level, as a Bedrock loot function asks for.
     *
     * The stack a pack's entry names is an ordinary book, which Java has no way of writing a stored
     * enchantment onto, so the book handed back is the enchanted one. An enchantment the game does
     * not have leaves the stack as it was and is named.
     */
    public static net.minecraft.world.item.ItemStack enchantedBook(
        net.minecraft.world.item.ItemStack stack, net.minecraft.core.RegistryAccess registries,
        String named, int level) {
        //? if >=26 {
        net.minecraft.core.Registry<net.minecraft.world.item.enchantment.Enchantment> registry =
            registries.lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        //?} else {
        /*net.minecraft.core.Registry<net.minecraft.world.item.enchantment.Enchantment> registry =
            registries.registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        *///?}

        Identifier id = Identifier.tryParse(named.indexOf(':') < 0 ? "minecraft:" + named : named);
        java.util.Optional<net.minecraft.world.item.enchantment.Enchantment> found =
            id == null ? java.util.Optional.empty() : registry.getOptional(id);
        if (found.isEmpty()) {
            at.ioexception.mcaddon.pack.GapReport.current().unsupported("loot enchantment " + named);
            return stack;
        }

        net.minecraft.world.item.ItemStack book = new net.minecraft.world.item.ItemStack(
            net.minecraft.world.item.Items.ENCHANTED_BOOK, Math.max(1, stack.getCount()));
        //? if >=1.21 {
        book.enchant(registry.wrapAsHolder(found.get()), level);
        //?} else {
        /*net.minecraft.world.item.EnchantedBookItem.addEnchantment(book,
            new net.minecraft.world.item.enchantment.EnchantmentInstance(found.get(), level));
        *///?}
        return book;
    }

    /**
     * How many enchantments a book is holding for whoever reads it.
     *
     * 1.20.5 moved them out of the item's own NBT list and onto a component beside every other one.
     */
    public static int storedEnchantmentCount(net.minecraft.world.item.ItemStack stack) {
        //? if >=1.21 {
        net.minecraft.world.item.enchantment.ItemEnchantments stored =
            stack.get(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS);
        return stored == null ? 0 : stored.size();
        //?} else {
        /*return net.minecraft.world.item.EnchantedBookItem.getEnchantments(stack).size();
        *///?}
    }

    private static int levelWithin(net.minecraft.util.RandomSource random,
        net.minecraft.world.item.enchantment.Enchantment enchantment) {
        int lowest = enchantment.getMinLevel();
        return lowest + random.nextInt(Math.max(1, enchantment.getMaxLevel() - lowest + 1));
    }

    /**
     * Paints a stack one of the sixteen dye colours, which is what a trade's `random_dye` asks for.
     *
     * 1.20.5 moved the colour off the item's display tag and onto a component of its own, and 26
     * dropped the flag beside it that said the item had been dyed rather than born coloured.
     */
    public static net.minecraft.world.item.ItemStack dyed(net.minecraft.world.item.ItemStack stack,
        net.minecraft.world.item.DyeColor colour) {
        //? if >=26.4 {
        /*stack.set(net.minecraft.core.component.DataComponents.DYED_COLOR,
            new net.minecraft.world.item.component.DyedItemColor(
                net.minecraft.util.CommonColors.TEXTURE_TINT_COLORS.pick(colour)));
        *///?} else if >=26 {
        stack.set(net.minecraft.core.component.DataComponents.DYED_COLOR,
            new net.minecraft.world.item.component.DyedItemColor(colour.getTextureDiffuseColor()));
        //?} else if >=1.21 {
        /*stack.set(net.minecraft.core.component.DataComponents.DYED_COLOR,
            new net.minecraft.world.item.component.DyedItemColor(colour.getTextureDiffuseColor(),
                true));
        *///?} else {
        /*float[] channels = colour.getTextureDiffuseColors();
        stack.getOrCreateTagElement("display").putInt("color",
            ((int) (channels[0] * 255) << 16) | ((int) (channels[1] * 255) << 8)
                | (int) (channels[2] * 255));
        *///?}
        return stack;
    }

    /**
     * The entity a loot table is describing the drops of, or null when there is none.
     *
     * 26 moved a loot context's parameters into the general context keys and renamed the readers
     * with them.
     */
    public static Entity lootSubject(
        net.minecraft.world.level.storage.loot.LootContext context) {
        //? if >=26.3 {
        /*return context.getOptional(
            net.minecraft.world.level.storage.loot.parameters.LootContextParams.THIS_ENTITY);
        *///?} elif >=26 {
        return context.getOptionalParameter(
            net.minecraft.world.level.storage.loot.parameters.LootContextParams.THIS_ENTITY);
        //?} else {
        /*return context.getParamOrNull(
            net.minecraft.world.level.storage.loot.parameters.LootContextParams.THIS_ENTITY);
        *///?}
    }

    /**
     * Whatever dealt the blow, or null when nothing did.
     *
     * 1.21 renamed the parameter from the killer to the attacker, because the same one answers a
     * blow that did not kill.
     */
    public static Entity lootKiller(
        net.minecraft.world.level.storage.loot.LootContext context) {
        //? if >=26.3 {
        /*return context.getOptional(
            net.minecraft.world.level.storage.loot.parameters.LootContextParams.ATTACKING_ENTITY);
        *///?} elif >=26 {
        return context.getOptionalParameter(
            net.minecraft.world.level.storage.loot.parameters.LootContextParams.ATTACKING_ENTITY);
        //?} else if >=1.21 {
        /*return context.getParamOrNull(
            net.minecraft.world.level.storage.loot.parameters.LootContextParams.ATTACKING_ENTITY);
        *///?} else {
        /*return context.getParamOrNull(
            net.minecraft.world.level.storage.loot.parameters.LootContextParams.KILLER_ENTITY);
        *///?}
    }

    public static net.minecraft.core.BlockPos lootOrigin(
        net.minecraft.world.level.storage.loot.LootContext context) {
        //? if >=26.3 {
        /*net.minecraft.world.phys.Vec3 origin = context.getOptional(
            net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN);
        *///?} elif >=26 {
        net.minecraft.world.phys.Vec3 origin = context.getOptionalParameter(
            net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN);
        //?} else {
        /*net.minecraft.world.phys.Vec3 origin = context.getParamOrNull(
            net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN);
        *///?}
        return origin == null ? net.minecraft.core.BlockPos.ZERO
            : net.minecraft.core.BlockPos.containing(origin);
    }

    /**
     * One item an advancement waits for a player to hold.
     *
     * 1.20.5 gave an item predicate a single field naming either an item or a tag, where before a
     * tag had a key of its own and an item was written as a list.
     */
    public static com.google.gson.JsonObject heldItem(String item) {
        com.google.gson.JsonObject predicate = new com.google.gson.JsonObject();
        //? if >=1.21 {
        predicate.addProperty("items", item);
        //?} else {
        /*if (item.startsWith("#")) {
            predicate.addProperty("tag", item.substring(1));
            return predicate;
        }
        com.google.gson.JsonArray items = new com.google.gson.JsonArray();
        items.add(item);
        predicate.add("items", items);
        *///?}
        return predicate;
    }

    /** Whether the game has an ominous bottle for a loot table to set the amplifier of. */
    public static boolean hasOminousBottle() {
        //? if >=1.21 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /** The enchantments on a stack, by name, with their levels. They became data-driven holders in 1.21. */
    public static Map<String, Integer> enchantmentsOf(net.minecraft.world.item.ItemStack stack) {
        //? if >=1.21 {
        net.minecraft.world.item.enchantment.ItemEnchantments enchantments =
            EnchantmentHelper.getEnchantmentsForCrafting(stack);
        return enchantments.keySet().stream().collect(Collectors.toMap(
            holder -> holder.unwrapKey().map(key -> Platform.idOf(key).getPath()).orElse(""),
            enchantments::getLevel, Math::max));
        //?} else {
        /*var registry = net.minecraft.core.registries.BuiltInRegistries.ENCHANTMENT;
        return EnchantmentHelper.getEnchantments(stack).entrySet().stream()
            .filter(enchantment -> registry.getKey(enchantment.getKey()) != null)
            .collect(Collectors.toMap(
                enchantment -> registry.getKey(enchantment.getKey()).getPath(),
                Map.Entry::getValue, Math::max));
        *///?}
    }

    /**
     * The key a loot table is asked for by, which became a registry key in 1.21.
     *
     * 1.20.1 names a table by its id alone, so there is nothing for it to be turned into there.
     */
    //? if >=1.21 {
    public static ResourceKey<net.minecraft.world.level.storage.loot.LootTable>
        lootTableKey(Identifier table) {
        return ResourceKey.create(net.minecraft.core.registries.Registries.LOOT_TABLE, table);
    }
    //?}

    /** Whether the server holds a loot table of this id. */
    public static boolean hasLootTable(net.minecraft.server.MinecraftServer server, Identifier table) {
        //? if >=1.21 {
        return server.reloadableRegistries().lookup()
            .lookupOrThrow(net.minecraft.core.registries.Registries.LOOT_TABLE).get(lootTableKey(table)).isPresent();
        //?} else {
        /*return server.getLootData().getLootTable(table) != net.minecraft.world.level.storage.loot.LootTable.EMPTY;
        *///?}
    }

    /**
     * What a loot table hands out, rolled without anything having to die for it.
     *
     * Bedrock names a table on a behaviour as readily as on a death, which is how a sneeze drops an
     * item and a swallowed mob leaves one behind. The table is still an entity's, so it is rolled
     * with what an entity table asks for: who it is about, where it stands and what hurt it. 1.21
     * moved the tables out of their own manager and into the reloadable registries, and started
     * naming them by registry key.
     */
    public static java.util.List<net.minecraft.world.item.ItemStack> rollLoot(ServerLevel level,
        Identifier table, Entity about) {
        return java.util.List.copyOf(lootTable(level, table).getRandomItems(lootAbout(level, about)
            .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.ENTITY)));
    }

    public static net.minecraft.world.level.storage.loot.LootTable lootTable(ServerLevel level,
        Identifier table) {
        //? if >=1.21 {
        return level.getServer().reloadableRegistries().getLootTable(lootTableKey(table));
        //?} else {
        /*return level.getServer().getLootData().getLootTable(table);
        *///?}
    }

    private static net.minecraft.world.level.storage.loot.LootParams.Builder lootAbout(
        ServerLevel level, Entity about) {
        return new net.minecraft.world.level.storage.loot.LootParams.Builder(level)
            .withParameter(net.minecraft.world.level.storage.loot.parameters
                .LootContextParams.THIS_ENTITY, about)
            .withParameter(net.minecraft.world.level.storage.loot.parameters
                .LootContextParams.ORIGIN, about.position())
            .withParameter(net.minecraft.world.level.storage.loot.parameters
                .LootContextParams.DAMAGE_SOURCE, level.damageSources().generic());
    }
}
