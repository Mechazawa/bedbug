package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.bedrock.BedrockAssets;
import at.ioexception.mcaddon.bedrock.EntitySounds;
import at.ioexception.mcaddon.bedrock.behaviour.LootTableDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.ServerEntityDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.TradeTable;
import at.ioexception.mcaddon.bedrock.behaviour.VanillaLoot;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;

import java.util.Map;

/**
 * An entity type a behaviour pack declares, bound to what the add-on that declares it says about it.
 *
 * Everything here is kept beside the type rather than on it, which is what lets a definition of the
 * same type from another release of its add-on take over. A nullable part is one the pack does not
 * state.
 *
 * @param gaps the report of the pack that declared the type
 * @param namespace the namespace of the add-on that declared the type
 * @param sounds what `sounds.json` says the entity makes
 * @param clips what the type's own behaviour pack declares in `animations` and `animation_controllers`
 * @param trades every trade table any declaration of the type names, under the path it was read from
 * @param bucket the bucket an entity of the type is scooped into
 */
public record AddonEntityType(EntityType<AddonEntity> type, ServerEntityDefinition definition, GapReport gaps,
    String namespace, EntitySounds sounds, BedrockAssets clips, Map<String, TradeTable> trades, Item bucket) {

    /** What a pack says about a type, or null for a type of the game's own. */
    public static AddonEntityType tryFrom(EntityType<?> type) {
        return AddonEntities.BOUND.get(type);
    }

    /** The report of the pack that declared a type, or the shared one for a type of the game's own. */
    public static GapReport gapsOf(EntityType<?> type) {
        return tryFrom(type) instanceof AddonEntityType own ? own.gaps : GapReport.SHARED;
    }

    /**
     * The loot table id a pack-relative table path names, for an entity of this type.
     *
     * `minecraft:loot` names the table by the path the file sits at inside the behaviour pack, and
     * the conversion files every table under the namespace the add-on's own content uses, so the id
     * is those two put together. Null when the type came from no converted pack.
     */
    public Identifier lootTable(String table, MinecraftServer server) {
        if (namespace == null) return null;

        return VanillaLoot.orJavasOwn(server, Platform.id(namespace, LootTableDefinition.javaPath(table)), table);
    }

    /** Null where no declaration of this type named that table, and where the entity names none. */
    public TradeTable tradeTable(String table) {
        return table == null ? null : trades.get(table);
    }
}
