package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.platform.PlatformLoot;
import at.ioexception.mcaddon.registry.AddonItems;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A villager trade table, flattened into the offers Java understands.
 *
 * Bedrock nests trades in tiers and groups, and a group offers only some of what it lists. Java has
 * no tiers of its own, so each offer remembers the tier it came from and a trader shows the offers
 * of every tier its earned experience has reached.
 */
public record TradeTable(List<Offer> offers, List<Integer> tierExperience, Borrowed borrowed) {

    public TradeTable(List<Offer> offers, List<Integer> tierExperience) {
        this(offers, tierExperience, null);
    }

    /**
     * The experience each of a Java villager's five levels asks for, which is what every one of
     * Bedrock's economy tables states for its five tiers.
     */
    private static final List<Integer> VILLAGER_LEVELS = List.of(0, 10, 70, 150, 250);

    /** Bedrock's name for each villager profession, against the name Java registers it under. */
    private static final Map<String, String> PROFESSIONS = Map.ofEntries(
        Map.entry("armorer", "armorer"), Map.entry("butcher", "butcher"),
        Map.entry("cartographer", "cartographer"), Map.entry("cleric", "cleric"),
        Map.entry("farmer", "farmer"), Map.entry("fisherman", "fisherman"),
        Map.entry("fletcher", "fletcher"), Map.entry("leather_worker", "leatherworker"),
        Map.entry("librarian", "librarian"), Map.entry("shepherd", "shepherd"),
        Map.entry("stone_mason", "mason"), Map.entry("tool_smith", "toolsmith"),
        Map.entry("weapon_smith", "weaponsmith"));

    /**
     * Mojang's own trade tables are not shipped, so a path naming one the pack lacks borrows the
     * offers Java's mob of the same kind makes for itself. A profession's table is named both under
     * `trading/economy_trades/` and, for the villager before the economy, under `trading/`.
     */
    private static final Map<String, TradeTable> VANILLA = vanillaTables();

    private static Map<String, TradeTable> vanillaTables() {
        Map<String, TradeTable> tables = new HashMap<>();
        //? if >=26.2 {
        EntityType<?> villager = net.minecraft.world.entity.EntityTypes.VILLAGER;
        EntityType<?> wanderer = net.minecraft.world.entity.EntityTypes.WANDERING_TRADER;
        //?} else {
        /*EntityType<?> villager = EntityType.VILLAGER;
        EntityType<?> wanderer = EntityType.WANDERING_TRADER;
        *///?}
        tables.put("trading/economy_trades/wandering_trader_trades.json",
            new TradeTable(List.of(), List.of(0), new Borrowed(wanderer, null)));
        PROFESSIONS.forEach((bedrock, java) -> {
            TradeTable table = new TradeTable(List.of(), VILLAGER_LEVELS, new Borrowed(villager, java));
            tables.put("trading/" + bedrock + "_trades.json", table);
            tables.put("trading/economy_trades/" + bedrock + "_trades.json", table);
        });
        return Map.copyOf(tables);
    }

    /** The Java mob whose own offers stand in for one of Mojang's tables, and its profession if a villager. */
    public record Borrowed(EntityType<?> kind, String profession) {

        /**
         * What Java's mob offers at one tier, counted from one. A villager made at that level
         * draws the offers of that level alone, which is how Java's own villager grows its shop.
         */
        public List<MerchantOffer> offers(ServerLevel level, int tier) {
            Entity lender = PlatformMobs.createMob(kind, level);
            if (profession != null && lender instanceof Villager villager) {
                villager.setVillagerData(PlatformMobs.villagerData(villager.getVillagerData(),
                    level.registryAccess(), profession, tier));
            }
            return lender instanceof Merchant merchant
                ? merchant.getOffers().stream().map(MerchantOffer::copy).toList() : List.of();
        }
    }

    /** One trade: what it takes, what it gives back, and how often it can be used. */
    public record Offer(TradeItem cost, TradeItem secondCost, TradeItem result, int maxUses,
        int experience, boolean rewardExperience, float priceMultiplier, int tier) {

        /**
         * The stacks the merchant screen shows, or null when the world cannot supply one of them.
         *
         * A trade whose result prices itself settles what it costs as it is built, because a Bedrock
         * function that names a price sits on the item handed over while the price it decides is on
         * the other side of the trade.
         */
        public Stacks build(RandomSource random, Entity trader) {
            if (!cost.offeredBy(trader) || !result.offeredBy(trader)
                || secondCost != null && !secondCost.offeredBy(trader)) {
                return null;
            }

            Built given = result.build(random, trader);
            if (given.stack().isEmpty()) return null;

            ItemStack paid = cost.build(random, trader).stack();
            if (paid.isEmpty()) return null;
            if (given.price() > 0) paid.setCount(Math.min(given.price(), paid.getMaxStackSize()));

            ItemStack second = secondCost == null ? ItemStack.EMPTY
                : secondCost.build(random, trader).stack();
            return new Stacks(paid, second, given.stack());
        }
    }

    /** What one trade puts on the merchant screen. */
    public record Stacks(ItemStack cost, ItemStack secondCost, ItemStack result) {
    }

    /**
     * A trade item as its functions have left it: the stack, and a price one of them settled.
     *
     * Most Bedrock item functions change only the stack. `enchant_book_for_trading` decides what the
     * trade costs as well, so the price travels back out beside the stack it was worked out from.
     */
    public record Built(ItemStack stack, int price) {

        Built holding(ItemStack replacement) {
            return new Built(replacement, price);
        }
    }

    /**
     * One side of a trade: which item, how many, what is run over the stack it becomes, and the
     * filters the trader has to pass for the item to be on offer at all.
     */
    public record TradeItem(String item, int count, List<JsonElement> functions, Filter filters) {

        /**
         * Asked of the trader as its offers are built, which is when Bedrock asks: a fisherman takes
         * the boat of its own biome and a cartographer in the nether sells no map.
         */
        public boolean offeredBy(Entity trader) {
            return filters.matches(new Filter.Context(trader, trader, null));
        }

        /** The stack this describes, with every function it names run over it. */
        public Built build(RandomSource random, Entity trader) {
            Named named = Named.of(item);
            Built built = new Built(named.stack(Math.max(1, count), trader.level().registryAccess()), 0);

            for (JsonElement element : functions) {
                if (element.isJsonObject()) {
                    built = applyFunction(element.getAsJsonObject(), built, random, trader,
                        named.id());
                }
            }
            return built;
        }
    }

    /**
     * The item a trade names: the id, and the data value Bedrock glues onto the end of it.
     *
     * `minecraft:wool:1` is the orange one of the sixteen wools Java split that id into, and an id
     * carrying no number at all means the first of whatever family it names.
     */
    private record Named(String id, int data) {
        static Named of(String named) {
            int colon = named == null ? -1 : named.lastIndexOf(':');
            String tail = colon > 0 ? named.substring(colon + 1) : "";
            return tail.matches("\\d+")
                ? new Named(named.substring(0, colon), Integer.parseInt(tail)) : new Named(named, 0);
        }

        ItemStack stack(int count, RegistryAccess registries) {
            if (id == null) return ItemStack.EMPTY;

            Item item = AddonItems.named(id + (data == 0 ? "" : ":" + data));
            if (item == null) {
                GapReport.current().unsupported("trade item " + id + (data == 0 ? "" : " " + data));
                return ItemStack.EMPTY;
            }

            ItemVariant variant = ItemVariant.tryFrom(id, data);
            if (variant != null) return variant.stack(item, count, registries);
            if (data != 0 && !DataValues.split(id) && !DataValues.ignoresData(id)) {
                GapReport.current().unsupported("trade item " + id + " " + data);
            }
            return new ItemStack(item, count);
        }
    }

    /**
     * Every field of a trade table this reads, qualified by the level carrying it.
     *
     * A field Java has no place for counts here once it is read, because reading it is what lets
     * `/mcaddon entities` name it.
     */
    private static final Set<String> HANDLES = Set.of(
        "table.format_version",
        "table.tiers", "tier.groups", "tier.trades", "tier.total_exp_required",
        "group.num_to_select", "group.trades",
        "trade.wants", "trade.gives", "trade.max_uses", "trade.trader_exp", "trade.reward_exp",
        "trade.weight", "item.item", "item.quantity", "item.choice", "item.functions",
        "item.price_multiplier", "item.filters");

    /**
     * Runs one function over the trade item a merchant is about to offer.
     *
     * The Bedrock id the trade named travels with the stack, because `random_aux_value` picks one
     * of the things that id stood for by number and a Java id no longer says which family it came
     * out of.
     */
    private static Built applyFunction(JsonObject function, Built built, RandomSource random,
        Entity trader, String item) {
        RegistryAccess registries = trader.level().registryAccess();
        ItemStack stack = built.stack();

        String name = Json.text(function, "function", "");
        int colon = name.indexOf(':');
        return switch (colon < 0 ? name : name.substring(colon + 1)) {
            case "set_count" -> {
                stack.setCount(Math.max(1, (int) Json.number(function, "count", stack.getCount())));
                yield built;
            }
            case "enchant_with_levels" -> built.holding(PlatformLoot.enchant(random, stack,
                (int) between(function.get("levels")), Json.bool(function, "treasure", false),
                registries));
            case "enchant_randomly" -> built.holding(PlatformLoot.enchant(random, stack,
                5 + random.nextInt(26), false, registries));
            case "random_dye" -> built.holding(PlatformLoot.dyed(stack,
                net.minecraft.world.item.DyeColor.byId(random.nextInt(DataValues.COLOURS))));
            case "random_aux_value" -> built.holding(
                picked(stack, item, (int) between(function.get("values")), registries));
            case "exploration_map" -> {
                String tag = LootTableDefinition.mapDestination(
                    Json.text(function, "destination", "buriedtreasure"));
                // No tag and no structure both leave no map, which leaves no trade, and is the
                // answer Java's own cartographer gives when it can find nowhere to point at.
                yield built.holding(tag == null ? ItemStack.EMPTY
                    : PlatformLoot.explorerMap(stack, trader, tag));
            }
            case "enchant_book_for_trading" -> book(function, built, random, registries);
            default -> {
                GapReport.current().unsupported("trade function " + name);
                yield built;
            }
        };
    }

    /**
     * The item a rolled data value names, or the stack as it stands where nothing answers the pair.
     *
     * The trade named one Bedrock id and the roll picks which of the items Java split it into is on
     * the counter, so the whole of the change is which item the stack holds.
     */
    private static ItemStack picked(ItemStack stack, String item, int data, RegistryAccess registries) {
        ItemVariant variant = ItemVariant.tryFrom(item, data);
        Item found = variant != null || DataValues.item(item, data) != null
            ? AddonItems.named(item + ":" + data) : null;
        if (found == null) {
            GapReport.current().unsupported("trade function random_aux_value " + item + " " + data);
            return stack;
        }
        return variant == null ? new ItemStack(found, stack.getCount())
            : variant.stack(found, stack.getCount(), registries);
    }

    /**
     * An enchanted book and what a villager charges for it.
     *
     * Bedrock states the price as a base, a base spread, and both again per level of whatever
     * enchantment the book landed on, which is the same arithmetic Java's own librarian trade does
     * in code. A book that could not be enchanted is priced at nothing and keeps the trade's own
     * quantity.
     */
    private static Built book(JsonObject function, Built built, RandomSource random,
        RegistryAccess registries) {
        int level = PlatformLoot.enchantBook(random, built.stack(), registries);
        if (level <= 0) return built;

        int spread = (int) Json.number(function, "base_random_cost", 0)
            + level * (int) Json.number(function, "per_level_random_cost", 0);
        int price = (int) Json.number(function, "base_cost", 0)
            + (spread > 0 ? random.nextInt(spread) : 0)
            + level * (int) Json.number(function, "per_level_cost", 0);
        return new Built(built.stack(), Math.max(1, price));
    }

    public static TradeTable read(BedrockPack pack, String path) {
        return pack.parsed(TradeTable.class.getName() + " " + path, () -> {
            Path file = pack.file(path);
            if (!Files.isRegularFile(file)) {
                TradeTable borrowed = VANILLA.get(path);
                if (borrowed != null) return borrowed;
                McAddon.LOGGER.warn("{} names a trade table it does not ship: {}", pack.displayName(), path);
                return new TradeTable(List.of(), List.of());
            }

            try {
                return readTiers(Json.parseObject(file));
            } catch (IOException | RuntimeException error) {
                McAddon.LOGGER.warn("Could not read {}: {}", path, error.toString());
                return new TradeTable(List.of(), List.of());
            }
        });
    }

    public int tiers() {
        return tierExperience.size();
    }

    /** How many tiers a trader holding this much experience has reached, and so may offer. */
    public int reached(int experience) {
        int count = 0;
        for (Integer required : tierExperience) {
            if (experience >= required) count++;
        }
        return Math.max(1, count);
    }

    private static TradeTable readTiers(JsonObject root) {
        List<Offer> offers = new ArrayList<>();
        List<Integer> required = new ArrayList<>();

        // Mojang's tables are stamped 1.18.10, 1.21.30 and 1.26.10 and every one writes the same tiers,
        // groups and trades, so `format_version` selects nothing.
        for (JsonElement element : Json.list(root, "tiers")) {
            if (!element.isJsonObject()) continue;

            JsonObject tier = element.getAsJsonObject();
            int index = required.size();
            required.add((int) Json.number(tier, "total_exp_required", 0));

            for (JsonElement group : Json.list(tier, "groups")) {
                if (group.isJsonObject()) offers.addAll(readGroup(group.getAsJsonObject(), index));
            }
            for (JsonElement trade : Json.list(tier, "trades")) {
                if (trade.isJsonObject()) offers.addAll(readTrade(trade.getAsJsonObject(), index));
            }
        }
        return new TradeTable(offers, required);
    }

    /** `num_to_select` is how many of a group's trades a villager actually offers. */
    private static List<Offer> readGroup(JsonObject group, int tier) {
        List<JsonObject> candidates = new ArrayList<>();
        for (JsonElement trade : Json.list(group, "trades")) {
            if (trade.isJsonObject()) candidates.add(trade.getAsJsonObject());
        }

        int wanted = (int) Json.number(group, "num_to_select", candidates.size());
        List<Offer> offers = new ArrayList<>();
        for (JsonObject trade : pick(candidates, wanted)) {
            offers.addAll(readTrade(trade, tier));
        }
        return offers;
    }

    /** Draws `wanted` trades without replacement, each trade's `weight` deciding how likely it is. */
    private static List<JsonObject> pick(List<JsonObject> candidates, int wanted) {
        if (wanted >= candidates.size()) return candidates;

        List<JsonObject> left = new ArrayList<>(candidates);
        List<JsonObject> chosen = new ArrayList<>();
        while (chosen.size() < Math.max(0, wanted) && !left.isEmpty()) {
            double total = left.stream().mapToDouble(trade -> Json.number(trade, "weight", 1)).sum();
            double point = ThreadLocalRandom.current().nextDouble() * total;

            int index = left.size() - 1;
            for (int i = 0; i < left.size(); i++) {
                point -= Json.number(left.get(i), "weight", 1);
                if (point <= 0) {
                    index = i;
                    break;
                }
            }
            chosen.add(left.remove(index));
        }
        return chosen;
    }

    /**
     * One Bedrock trade, as the offers it becomes.
     *
     * A `choice` on what the trade wants lists items any one of which pays for it, and a Java offer
     * names one cost, so the trade becomes one offer per item on that list.
     */
    private static List<Offer> readTrade(JsonObject trade, int tier) {
        List<JsonElement> wants = Json.list(trade, "wants");
        List<JsonElement> gives = Json.list(trade, "gives");
        if (wants.isEmpty() || gives.isEmpty()) return List.of();

        List<TradeItem> costs = alternatives(wants.get(0));
        TradeItem second = wants.size() > 1 ? only(wants.get(1)) : null;
        TradeItem result = only(gives.get(0));
        if (costs.isEmpty() || result == null || result.item() == null) return List.of();

        // The defaults are the ones Mojang's Trade schema states.
        int maxUses = (int) Json.number(trade, "max_uses", 7);
        int experience = (int) Json.number(trade, "trader_exp", 1);
        boolean reward = Json.bool(trade, "reward_exp", true);
        float multiplier = (float) Json.number(stated(wants.get(0)), "price_multiplier", 0);

        return costs.stream()
            .filter(cost -> cost.item() != null)
            .map(cost -> new Offer(cost, second, result, maxUses, experience, reward, multiplier, tier))
            .toList();
    }

    /** Every item that pays for a trade, which is the `choice` list or the one item named. */
    private static List<TradeItem> alternatives(JsonElement side) {
        JsonObject entry = entryOf(side);
        List<JsonElement> choices = Json.list(entry, "choice");
        if (choices.isEmpty()) return List.of(item(entry, entry));

        return choices.stream().filter(JsonElement::isJsonObject)
            .map(choice -> item(choice.getAsJsonObject(), entry)).toList();
    }

    /** A trade's own side, which is the entry itself unless a `choice` list stands in its place. */
    private static JsonObject stated(JsonElement side) {
        JsonObject entry = entryOf(side);
        List<JsonElement> choices = Json.list(entry, "choice");
        return !choices.isEmpty() && !entry.has("price_multiplier") && choices.get(0).isJsonObject()
            ? choices.get(0).getAsJsonObject() : entry;
    }

    /** The first item of a side, and a report when a choice list there loses its alternatives. */
    private static TradeItem only(JsonElement side) {
        List<TradeItem> found = alternatives(side);
        if (found.size() > 1) GapReport.current().unsupported("trade choice beyond the first cost");
        return found.isEmpty() ? null : found.get(0);
    }

    private static JsonObject entryOf(JsonElement side) {
        return side.isJsonObject() ? side.getAsJsonObject() : new JsonObject();
    }

    /** A choice states its own quantity and filters where it has them, and takes the trade's otherwise. */
    private static TradeItem item(JsonObject entry, JsonObject outer) {
        JsonElement quantity = entry.has("quantity") ? entry.get("quantity") : outer.get("quantity");
        JsonElement filters = entry.has("filters") ? entry.get("filters") : outer.get("filters");
        return new TradeItem(Json.text(entry, "item", null), (int) between(quantity),
            Json.list(entry, "functions"), Filter.parse(filters));
    }

    /** A quantity or a level is a number or a range the trade picks from when it is offered. */
    private static double between(JsonElement value) {
        if (value == null) return 1;
        if (value.isJsonPrimitive()) return Json.number(value, 1);
        if (!value.isJsonObject()) return 1;

        JsonObject range = value.getAsJsonObject();
        double low = Json.number(range, "min", 1);
        double high = Json.number(range, "max", low);
        return high <= low ? low : low + ThreadLocalRandom.current().nextDouble() * (high - low + 1);
    }
}
