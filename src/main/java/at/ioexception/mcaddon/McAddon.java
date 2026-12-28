package at.ioexception.mcaddon;

import at.ioexception.mcaddon.pack.PackDiscovery;
import at.ioexception.mcaddon.pack.PackSet;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.network.Channels;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.registry.AddonBrewing;
import at.ioexception.mcaddon.registry.AddonCreativeTab;
import at.ioexception.mcaddon.registry.AddonSpawns;
import at.ioexception.mcaddon.registry.AddonWorldgen;
import at.ioexception.mcaddon.resource.AddonPacks;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public final class McAddon implements ModInitializer {
    public static final String MOD_ID = "mcaddon";

    /**
     * This mod's own version, which is part of what says a converted pack is out of date.
     *
     * What the conversion produces is a function of the pack and of the code that read it, so a
     * build that converts differently has to be told apart from the one before it. Without this a
     * pack converted by an older build is reused whole, and a fix to the conversion reaches nobody
     * who already had that pack installed.
     */
    public static final String VERSION = net.fabricmc.loader.api.FabricLoader.getInstance()
        .getModContainer(MOD_ID)
        .map(container -> container.getMetadata().getVersion().getFriendlyString())
        .orElse("dev");
    /**
     * What a client and a server running this mod must agree on to share a world. A client joins a
     * server whose number equals its own, whatever either's version.
     *
     * Raise it with any change to a payload format or an instruction body the two exchange, or to
     * conversion output that reaches a registry or a value the server syncs, since each side converts
     * the server's archives itself.
     */
    public static final int PROTOCOL = 1;
    public static final Logger LOGGER = LoggerFactory.getLogger("Bedrock Add-ons");

    private static PackSet packs = new PackSet(List.of(), List.of());

    public static Identifier id(String path) {
        return Platform.id(MOD_ID, path);
    }

    /** The packs found at startup. Empty until the mod has initialised. */
    public static PackSet packs() {
        return packs;
    }

    /**
     * Scanning happens here, not lazily, because sound events, items, blocks and entity types all
     * have to be registered before the registries freeze, and every one of them comes from a pack.
     */
    @Override
    public void onInitialize() {
        // Before the packs are read, because a converted loot table names this condition type and
        // this function type, and the game looks both names up as it parses the table.
        at.ioexception.mcaddon.bedrock.behaviour.BedrockCondition.register();
        at.ioexception.mcaddon.bedrock.behaviour.BedrockFunction.register();
        // Before the packs are read, for the same reason: a converted feature names these types.
        at.ioexception.mcaddon.worldgen.BedrockFeatures.register();
        // Before the packs are read, because a pack may name Bedrock's border block anywhere it
        // names a block or an item.
        at.ioexception.mcaddon.block.BorderBlock.register();

        at.ioexception.mcaddon.bedrock.molang.MolangParser.reportMissingVariablesTo(name ->
            at.ioexception.mcaddon.pack.GapReport.current().undeclared("Molang " + name + " read before it was set"));

        packs = PackDiscovery.scan();
        packs.report().forEach(LOGGER::debug);
        packs.problems().forEach(problem -> LOGGER.warn(problem.english()));

        ActiveAddons.onActivate(at.ioexception.mcaddon.server.EntityPropertySync::follow);
        ActiveAddons.install(AddonPacks.convert(packs));
        // After the items, because a brewing recipe naming a pack's own bottle has to find it.
        AddonBrewing.register();
        // The worldgen before the spawn rules, because a spawn rule may select on a tag only a
        // pack's own biome carries.
        AddonWorldgen.register(ActiveAddons.installed().converted());
        AddonSpawns.register(ActiveAddons.installed());
        // Once the add-ons' own entities, items and blocks are registered, because a function line
        // naming one of them translates only once the name can be found.
        AddonPacks.reportFunctionLines(ActiveAddons.active());
        // Logged after the spawn rules are read and the function lines translated, because what
        // either drops belongs in the same register as the components an entity declares.
        at.ioexception.mcaddon.server.ServerHooks.entitiesReport().forEach(LOGGER::debug);
        ActiveAddons.loaded().stream()
            .map(addon -> at.ioexception.mcaddon.report.Compatibility.of(addon, null, null))
            .map(at.ioexception.mcaddon.report.Compatibility::logLine)
            .forEach(LOGGER::info);
        AddonCreativeTab.register();
        Channels.register();
        at.ioexception.mcaddon.network.SyncChannels.register();
        at.ioexception.mcaddon.server.AddonSyncTask.register();
        at.ioexception.mcaddon.server.AddonSyncLogin.register();
        at.ioexception.mcaddon.sync.ServedArchives.register();
        at.ioexception.mcaddon.server.PacketLimits.register();
        ServerHooks.register();
        at.ioexception.mcaddon.structure.PackStructures.register();
        at.ioexception.mcaddon.gametest.ServerHangWatchdog.fromProperty()
            .ifPresent(at.ioexception.mcaddon.gametest.ServerHangWatchdog::start);
    }
}
