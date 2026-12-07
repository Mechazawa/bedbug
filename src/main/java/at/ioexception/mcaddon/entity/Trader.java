package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.TradeTable;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

import java.util.ArrayList;
import java.util.List;

/**
 * The shop an add-on entity keeps: the offers on its counter, the experience its trades earned it,
 * the tiers that experience opened, and the gossip of the players who cured it.
 */
public final class Trader {
    private final AddonEntity owner;
    private Player customer;
    private MerchantOffers offers;
    private List<TradeTable.Offer> shown = new ArrayList<>();
    private int offeredTiers = -1;
    /** The table the offers on the screen were built out of, so a group naming another rebuilds them. */
    private TradeTable offered;
    private boolean overridden;
    /** Offers `persist_trades` carried here, kept until the entity next trades by a table of its own. */
    private boolean kept;
    private final CureGossip cured = new CureGossip();
    private int experience;
    private long lastResupplyDay = -1;

    Trader(AddonEntity owner) {
        this.owner = owner;
    }

    /**
     * The trade table the entity offers at this moment, or null while it names none.
     *
     * Bedrock states the table inside the group that gives a trader its stock, so which file is
     * offered moves with the group that arrived. Every table either component names was read while
     * the pack was in hand, so what is left here is picking between them.
     */
    public TradeTable table() {
        String table = owner.components().text("minecraft:trade_table", "table");
        if (table == null) table = owner.components().text("minecraft:economy_trade_table", "table");

        return AddonEntities.tradeTable(owner.getType(), table);
    }

    final Player customer() {
        return customer;
    }

    /** Takes the player trading, or with null lets the last one go and drops the prices made for them. */
    final void serve(Player player) {
        customer = player;
        if (player == null && offers != null) offers.forEach(MerchantOffer::resetSpecialPriceDiff);
    }

    /**
     * Opens the trading screen to the player, with the offers priced as Java's villager prices them
     * for its reputation: each offer moves by the reputation times its price multiplier.
     *
     * The title is the `display_name` of the table the entity trades by, a key of the pack's own
     * text, or the entity's own name where that table states none.
     */
    final void openTo(Player player) {
        customer = player;
        int reputation = cured.reputation(player.getUUID());
        if (reputation != 0) {
            offers().forEach(offer -> offer.addToSpecialPriceDiff(
                -Mth.floor(reputation * offer.getPriceMultiplier())));
        }

        String named = owner.components().text("minecraft:trade_table", "table") != null
            ? owner.components().text("minecraft:trade_table", "display_name")
            : owner.components().text("minecraft:economy_trade_table", "display_name");
        owner.openTradingScreen(player,
            named == null ? owner.getDisplayName() : Component.translatable(named), 1);
    }

    /**
     * Built once per tier the trader has reached, because a Bedrock group picks a random few of the
     * trades it lists and rebuilding would hand the player a different shop each time they opened it.
     *
     * A tier states the experience its trader needs before it trades at all, so the shop grows as
     * the trader earns it.
     */
    final MerchantOffers offers() {
        TradeTable trades = table();
        int reached = trades == null ? 0 : trades.reached(experience);
        if (kept && trades != null) {
            kept = false;
            offered = trades;
            offeredTiers = reached;
        }
        if (offers != null && (overridden || reached == offeredTiers && trades == offered)) {
            return offers;
        }

        if (trades != null && trades.borrowed() != null) {
            lendTiers(trades, reached);
        } else {
            offered = trades;
            offeredTiers = reached;
            offers = new MerchantOffers();
            shown = new ArrayList<>();
            if (trades != null) {
                AddonEntities.gapsOf(owner.getType()).during(() ->
                    trades.offers().stream().filter(offer -> offer.tier() < reached).forEach(this::add));
            }
        }
        owner.saveTrading();
        return offers;
    }

    /**
     * Adds what Java's own mob offers at each tier reached since the offers were last built, so a
     * tier already on the counter keeps the trades and the uses it had.
     */
    private void lendTiers(TradeTable trades, int reached) {
        if (offers == null || trades != offered) {
            offers = new MerchantOffers();
            shown = new ArrayList<>();
            offeredTiers = 0;
        }
        for (int tier = offeredTiers + 1; tier <= reached; tier++) {
            offers.addAll(trades.borrowed().offers((ServerLevel) owner.level(), tier));
        }
        offered = trades;
        offeredTiers = reached;
    }

    private void add(TradeTable.Offer offer) {
        TradeTable.Stacks stacks = offer.build(owner.level().getRandom(), owner);
        if (stacks == null) return;

        offers.add(Platform.offer(stacks.cost(), stacks.secondCost(), stacks.result(),
            offer.maxUses(), offer.rewardExperience() ? offer.experience() : 0,
            offer.priceMultiplier()));
        shown.add(offer);
    }

    final void override(MerchantOffers replacement) {
        offers = replacement;
        overridden = true;
    }

    /**
     * A trade's `trader_exp` counts towards the next tier whether or not the player was rewarded.
     *
     * `reward_exp` decides only whether the player gets orbs, which is what the offer's own value
     * holds, so the amount the trader earns is read back off the Bedrock trade instead.
     */
    final void traded(MerchantOffer offer) {
        offer.increaseUses();
        int index = offers == null ? -1 : offers.indexOf(offer);
        experience += index >= 0 && index < shown.size() ? shown.get(index).experience() : offer.getXp();
        publishTier(table());
        owner.saveTrading();
    }

    final int experience() {
        return experience;
    }

    /**
     * Publishes how many tiers the table was written in, which survives Java's single list of offers
     * only as the number a pack's own controllers read back, and the tier reached.
     */
    final void publishTiers() {
        TradeTable trades = table();
        if (trades != null) owner.setValue("max_trade_tier", (double) trades.tiers());
        publishTier(trades);
    }

    /**
     * The tier the trader has reached, which `query.trade_tier` reads back. Bedrock counts tiers from
     * nought, so a trader still offering only its first tier answers 0.
     */
    private void publishTier(TradeTable trades) {
        if (trades != null) owner.setValue("trade_tier", (double) (trades.reached(experience) - 1));
    }

    /** Decays the cure gossip, a day of game time at a time. */
    final void age() {
        if (cured.age(owner.level().getGameTime())) owner.saveTrading();
    }

    /**
     * Restocks the trades a pack said should come back.
     *
     * Bedrock counts the restock in days and Java counts the world's own time, so a day is the
     * twenty-four thousand ticks the game already measures one by.
     */
    final void resupply() {
        if (offers == null || !owner.components().has("minecraft:trade_resupply")) return;

        long day = owner.level().getGameTime() / 24000L;
        if (day == lastResupplyDay) return;

        lastResupplyDay = day;
        offers.forEach(MerchantOffer::resetUses);
    }

    /** Takes over the trading experience of the trader before it, and the tiers that opens. */
    public void keepLevelOf(Trader before) {
        experience = before.experience;
    }

    /**
     * What a trader takes of the one it was before a transformation, and of whoever caused it.
     *
     * Offers the old one's table marked `persist_trades`, or carried here already, stay whole and wait
     * for a table to trade by. A `convert_trades_economy` table hands an `economy_trade_table` its
     * fresh offers with the result components of the old trade for the same items. A player who
     * caused the transformation cured this trader, which `cured_discount` turns into gossip a later
     * trade prices by.
     */
    public void inherit(Trader before, Entity cause) {
        boolean persists = before.kept
            || before.owner.components().flag("minecraft:trade_table", "persist_trades", false)
            || before.owner.components().flag("minecraft:economy_trade_table", "persist_trades", false);
        boolean converts = before.owner.components().flag("minecraft:trade_table", "convert_trades_economy", false)
            && owner.components().live("minecraft:economy_trade_table") != null;
        MerchantOffers old = (persists || converts) && before.table() != null ? before.offers() : before.offers;

        if (persists && old != null) {
            offers = old;
            shown = before.shown;
            TradeTable table = table();
            kept = table == null;
            offered = table;
            offeredTiers = table == null ? -1 : table.reached(experience);
        } else if (converts && old != null) {
            offers().forEach(fresh -> old.stream()
                .filter(was -> sameTrade(was, fresh))
                .findFirst()
                .ifPresent(was -> fresh.getResult().applyComponents(was.getResult().getComponentsPatch())));
        }
        JsonObject economy = owner.components().live("minecraft:economy_trade_table");
        if (cause instanceof Player player && economy != null) {
            cured.cure(player.getUUID(), economy, owner.level().getGameTime());
        }
        if (table() != null) offers();
        owner.saveTrading();
    }

    private static boolean sameTrade(MerchantOffer one, MerchantOffer other) {
        return one.getBaseCostA().getItem() == other.getBaseCostA().getItem()
            && one.getCostB().getItem() == other.getCostB().getItem()
            && one.getResult().getItem() == other.getResult().getItem();
    }

    /**
     * What the trader keeps between sessions: the offers with their uses, the experience, which
     * trades of the table are on the counter and the cure gossip. Null while it has no offers.
     */
    final JsonObject saved(RegistryOps<JsonElement> ops) {
        if (offers == null) return null;

        JsonObject saved = new JsonObject();
        MerchantOffers.CODEC.encodeStart(ops, offers).result().ifPresent(json -> saved.add("offers", json));
        saved.addProperty("experience", experience);

        TradeTable trades = table();
        JsonArray indices = new JsonArray();
        if (trades != null) shown.forEach(offer -> indices.add(trades.offers().indexOf(offer)));
        saved.add("shown", indices);
        saved.addProperty("kept", kept);
        cured.writeTo(saved);
        return saved;
    }

    final void readFrom(JsonObject saved, RegistryOps<JsonElement> ops) {
        experience = (int) Json.number(saved, "experience", 0);
        kept = saved.has("kept") && saved.get("kept").getAsBoolean();
        cured.readFrom(saved);

        if (saved.has("offers")) {
            MerchantOffers.CODEC.parse(ops, saved.get("offers")).result().ifPresent(restored -> {
                offers = restored;
                TradeTable trades = table();
                offered = trades;
                offeredTiers = trades == null ? 0 : trades.reached(experience);
                shown = new ArrayList<>();
                if (trades == null) return;
                Json.list(saved, "shown").forEach(index -> {
                    int at = index.getAsInt();
                    if (at >= 0 && at < trades.offers().size()) shown.add(trades.offers().get(at));
                });
            });
        }
        publishTier(table());
    }
}
