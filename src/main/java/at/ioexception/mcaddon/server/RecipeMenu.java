package at.ioexception.mcaddon.server;

//? if >=26 {
import at.ioexception.mcaddon.mixin.CraftingMenuAccessor;
import at.ioexception.mcaddon.mixin.ItemCombinerMenuAccessor;
import at.ioexception.mcaddon.mixin.StonecutterMenuAccessor;
import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SelectableRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;

import java.util.List;
import java.util.Optional;

/**
 * An open menu that crafts by recipe: the player's own two by two grid, a crafting table, a
 * stonecutter or a smithing table.
 *
 * These are the menus whose result a script hears as `playerCraftRecipe` and whose slots a
 * `RecipeCraftingContext` reads. The block is null for the player's own grid.
 */
public record RecipeMenu(AbstractContainerMenu menu, List<Slot> inputs, Slot result, BlockPos block) {
    /** The recipe menu a player's open menu is, or null for any other menu. */
    public static RecipeMenu tryFrom(AbstractContainerMenu menu) {
        return switch (menu) {
            case InventoryMenu grid -> new RecipeMenu(grid, grid.getInputGridSlots(), grid.getResultSlot(), null);
            case CraftingMenu table -> new RecipeMenu(table, table.getInputGridSlots(), table.getResultSlot(),
                at(((CraftingMenuAccessor) table).mcaddon$access()));
            case StonecutterMenu cutter -> new RecipeMenu(cutter, List.of(cutter.getSlot(StonecutterMenu.INPUT_SLOT)),
                cutter.getSlot(StonecutterMenu.RESULT_SLOT), at(((StonecutterMenuAccessor) cutter).mcaddon$access()));
            case SmithingMenu smithing -> new RecipeMenu(smithing,
                List.of(smithing.getSlot(0), smithing.getSlot(1), smithing.getSlot(2)),
                smithing.getSlot(smithing.getResultSlot()),
                at(((ItemCombinerMenuAccessor) smithing).mcaddon$access()));
            case null, default -> null;
        };
    }

    private static BlockPos at(ContainerLevelAccess access) {
        return access.evaluate((level, position) -> position).orElse(null);
    }

    public boolean standsAt(BlockPos position) {
        return position.equals(block);
    }

    /** The ids of the recipes the inputs as they stand make, which is one at most outside a stonecutter. */
    public List<String> validRecipes(ServerLevel level) {
        return switch (menu) {
            case StonecutterMenu cutter -> cutter.getVisibleRecipes().entries().stream()
                .map(entry -> entry.recipe().recipe())
                .flatMap(Optional::stream)
                .map(RecipeMenu::idOf)
                .toList();
            case SmithingMenu smithing -> level.recipeAccess()
                .getRecipeFor(RecipeType.SMITHING, new SmithingRecipeInput(item(0), item(1), item(2)), level)
                .map(RecipeMenu::idOf).stream().toList();
            case AbstractCraftingMenu grid -> level.recipeAccess()
                .getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(grid.getGridWidth(), grid.getGridHeight(),
                    inputs.stream().map(Slot::getItem).toList()), level)
                .map(RecipeMenu::idOf).stream().toList();
            default -> List.of();
        };
    }

    /**
     * Picks the recipe a stonecutter crafts, the way its button does. A grid and a smithing table
     * craft the one recipe their inputs make, so there an id is only checked against it.
     */
    public boolean select(Player player, ServerLevel level, String recipeId) {
        if (!(menu instanceof StonecutterMenu cutter)) return validRecipes(level).contains(recipeId);

        List<SelectableRecipe.SingleInputEntry<?>> entries = List.copyOf(cutter.getVisibleRecipes().entries());
        for (int index = 0; index < entries.size(); index++) {
            Optional<? extends RecipeHolder<?>> recipe = entries.get(index).recipe().recipe();
            if (recipe.isPresent() && idOf(recipe.get()).equals(recipeId)) {
                cutter.clickMenuButton(player, index);
                return true;
            }
        }
        return false;
    }

    private ItemStack item(int input) {
        return inputs.get(input).getItem();
    }

    private static String idOf(RecipeHolder<?> recipe) {
        return Platform.idOf(recipe.id()).toString();
    }
}
//?}
