package at.ioexception.mcaddon.script.surface;

//? if >=26 {
import at.ioexception.mcaddon.script.ScriptCoverage;
import at.ioexception.mcaddon.server.RecipeMenu;
import com.google.gson.JsonArray;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.graalvm.polyglot.HostAccess;

/**
 * `BlockRecipeCraftingComponent` with its `RecipeCraftingContext`, and `BlockRecipeProcessingComponent`.
 *
 * A crafting table, a stonecutter and a smithing table carry the first, and a context is the menu one
 * player has open at one of them, named by the player and the menu's container id so that a menu
 * closed and opened again is a new context. A crafter carries the second.
 */
public final class Recipes extends Surface {
    public Recipes(MinecraftServer server, ScriptCoverage coverage) {
        super(server, coverage);
    }

    @HostAccess.Export
    public boolean crafts(String dimension, int x, int y, int z) {
        BlockState state = state(dimension, x, y, z);
        return state != null && (state.is(Blocks.CRAFTING_TABLE) || state.is(Blocks.STONECUTTER)
            || state.is(Blocks.SMITHING_TABLE));
    }

    /** The ids of the players with a menu open at the block, as a JSON array. */
    @HostAccess.Export
    public String players(String dimension, int x, int y, int z) {
        JsonArray players = new JsonArray();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (openAt(player, dimension, x, y, z) != null) players.add(player.getStringUUID());
        }
        return players.toString();
    }

    /** The container id of the menu the player has open at the block, or -1 when there is none. */
    @HostAccess.Export
    public int context(String dimension, int x, int y, int z, String playerId) {
        RecipeMenu open = entity(playerId) instanceof ServerPlayer player ? openAt(player, dimension, x, y, z) : null;
        return open == null ? -1 : open.menu().containerId;
    }

    @HostAccess.Export
    public boolean isValid(String playerId, int containerId) {
        return open(playerId, containerId) != null;
    }

    @HostAccess.Export
    public int inputCount(String playerId, int containerId) {
        RecipeMenu open = open(playerId, containerId);
        return open == null ? -1 : open.inputs().size();
    }

    @HostAccess.Export
    public String input(String playerId, int containerId, int slot) {
        RecipeMenu open = open(playerId, containerId);
        return open == null ? null : Containers.json(open.inputs().get(slot).getItem());
    }

    @HostAccess.Export
    public void setInput(String playerId, int containerId, int slot, String itemJson) {
        RecipeMenu open = open(playerId, containerId);
        if (open == null) return;

        Slot input = open.inputs().get(slot);
        input.set(Containers.stack(itemJson, ItemStack.EMPTY));
        open.menu().broadcastChanges();
    }

    @HostAccess.Export
    public String output(String playerId, int containerId) {
        RecipeMenu open = open(playerId, containerId);
        return open == null ? null : Containers.json(open.result().getItem());
    }

    @HostAccess.Export
    public String validRecipes(String playerId, int containerId) {
        RecipeMenu open = open(playerId, containerId);
        JsonArray ids = new JsonArray();
        if (open != null) open.validRecipes(levelOf(playerId)).forEach(ids::add);
        return ids.toString();
    }

    /** Whether the id named a recipe the inputs make, which a stonecutter then crafts. */
    @HostAccess.Export
    public boolean select(String playerId, int containerId, String recipeId) {
        RecipeMenu open = open(playerId, containerId);
        if (open == null || !open.select((ServerPlayer) entity(playerId), levelOf(playerId), namespaced(recipeId))) {
            return false;
        }
        open.menu().broadcastChanges();
        return true;
    }

    private RecipeMenu open(String playerId, int containerId) {
        if (!(entity(playerId) instanceof ServerPlayer player) || player.containerMenu.containerId != containerId) {
            return null;
        }
        RecipeMenu open = RecipeMenu.tryFrom(player.containerMenu);
        return open != null && open.block() != null && player.containerMenu.stillValid(player) ? open : null;
    }

    private RecipeMenu openAt(ServerPlayer player, String dimension, int x, int y, int z) {
        RecipeMenu open = RecipeMenu.tryFrom(player.containerMenu);
        return open != null && dimensionOf(player.level()).equals(dimension) && open.standsAt(new BlockPos(x, y, z))
            ? open : null;
    }

    private ServerLevel levelOf(String playerId) {
        Entity player = entity(playerId);
        return (ServerLevel) player.level();
    }

    // The crafter

    @HostAccess.Export
    public boolean processes(String dimension, int x, int y, int z) {
        return crafter(dimension, x, y, z) != null;
    }

    @HostAccess.Export
    public String processingInput(String dimension, int x, int y, int z, int slot) {
        CrafterBlockEntity crafter = crafter(dimension, x, y, z);
        return crafter == null ? null : Containers.json(crafter.getItem(slot));
    }

    @HostAccess.Export
    public void setProcessingInput(String dimension, int x, int y, int z, int slot, String itemJson) {
        CrafterBlockEntity crafter = crafter(dimension, x, y, z);
        if (crafter != null) crafter.setItem(slot, Containers.stack(itemJson, ItemStack.EMPTY));
    }

    @HostAccess.Export
    public boolean processingSlotEnabled(String dimension, int x, int y, int z, int slot) {
        CrafterBlockEntity crafter = crafter(dimension, x, y, z);
        return crafter != null && !crafter.isSlotDisabled(slot);
    }

    /** Java keeps a slot that holds an item enabled, so disabling one is refused until it is empty. */
    @HostAccess.Export
    public void setProcessingSlotEnabled(String dimension, int x, int y, int z, int slot, boolean enabled) {
        CrafterBlockEntity crafter = crafter(dimension, x, y, z);
        if (crafter != null) crafter.setSlotState(slot, enabled);
    }

    /** What the crafter would craft from its inputs as they stand, which is what it drops when powered. */
    @HostAccess.Export
    public String processingOutput(String dimension, int x, int y, int z) {
        CrafterBlockEntity crafter = crafter(dimension, x, y, z);
        if (crafter == null) return null;

        CraftingInput input = crafter.asCraftInput();
        return CrafterBlock.getPotentialResults((ServerLevel) crafter.getLevel(), input)
            .map(recipe -> Containers.json(recipe.value().assemble(input)))
            .orElse(null);
    }

    private CrafterBlockEntity crafter(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        BlockPos position = new BlockPos(x, y, z);
        if (level == null || !level.isLoaded(position)) return null;
        return level.getBlockEntity(position) instanceof CrafterBlockEntity crafter ? crafter : null;
    }

    private BlockState state(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        BlockPos position = new BlockPos(x, y, z);
        return level == null || !level.isLoaded(position) ? null : level.getBlockState(position);
    }
}
//?}
