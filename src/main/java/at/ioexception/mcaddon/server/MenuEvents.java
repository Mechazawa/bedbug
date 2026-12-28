package at.ioexception.mcaddon.server;

//? if >=26 {
import at.ioexception.mcaddon.script.ScriptHost;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * What a player's clicks in a menu tell a pack's script: a recipe crafted, and an item taken onto
 * the cursor or put down from it.
 *
 * Both are worked out on the server from the click Java handles there, so the creative inventory
 * screen, which the client runs on its own and tells the server only the slots it changed, raises
 * neither. The events are delivered once the tick is done, as Bedrock delivers an after event.
 */
public final class MenuEvents {
    /** Set while a shift click moves a result, which counts each craft once there and not per take. */
    private static boolean quickMoving;

    private MenuEvents() {
    }

    /** One shift click step, which takes one craft's result out of a recipe menu's result slot. */
    public static ItemStack quickMoved(Player player, AbstractContainerMenu menu, int index, Supplier<ItemStack> move) {
        boolean outer = !quickMoving;
        quickMoving = true;
        ItemStack moved;
        try {
            moved = move.get();
        } finally {
            if (outer) quickMoving = false;
        }

        RecipeMenu recipe = RecipeMenu.tryFrom(menu);
        if (!moved.isEmpty() && recipe != null && index >= 0 && index < menu.slots.size()
            && menu.getSlot(index) == recipe.result()) {
            crafted(player, recipe, moved);
        }
        return moved;
    }

    /**
     * A result taken by a click, a hotbar key or a drop key. The owner is the slot or the menu whose
     * `onTake` ran, which has to be the result of the player's open recipe menu.
     */
    public static void taken(Player player, Object owner, ItemStack carried) {
        if (quickMoving || carried.isEmpty()) return;

        RecipeMenu recipe = RecipeMenu.tryFrom(player.containerMenu);
        if (recipe != null && (owner == recipe.result() || owner == recipe.menu())) crafted(player, recipe, carried);
    }

    private static void crafted(Player player, RecipeMenu recipe, ItemStack result) {
        if (!(player instanceof ServerPlayer server)) return;
        ScriptHost scripts = ServerSession.of(server).scripts();
        if (scripts == null) return;

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("player", ScriptHost.EntityHandle.of(player));
        fields.put("itemStack", WorldEvents.item(result));
        if (recipe.block() != null) fields.put("block", WorldEvents.block(player.level(), recipe.block()));
        scripts.queueWorldEvent("playerCraftRecipe", fields);
    }

    /**
     * What one click did to the cursor. A stack of the same item that grew was grabbed and one that
     * shrank was released, by the difference. Any other change releases what the cursor held and
     * grabs what it holds now. A click outside the menu drops the cursor into the world, which
     * reaches no container; a drag ends there too and is counted.
     */
    public static void cursorMoved(Player player, int slotIndex, ContainerInput input, ItemStack before,
        ItemStack after) {
        if (!(player instanceof ServerPlayer) || slotIndex < 0 && input != ContainerInput.QUICK_CRAFT) return;

        if (!before.isEmpty() && !after.isEmpty() && ItemStack.isSameItem(before, after)) {
            int change = after.getCount() - before.getCount();
            if (change > 0) cursor(player, "playerCursorItemGrab", after.copyWithCount(change));
            if (change < 0) cursor(player, "playerCursorItemRelease", before.copyWithCount(-change));
            return;
        }
        if (!before.isEmpty()) cursor(player, "playerCursorItemRelease", before);
        if (!after.isEmpty()) cursor(player, "playerCursorItemGrab", after);
    }

    private static void cursor(Player player, String event, ItemStack item) {
        ScriptHost scripts = ServerSession.scriptsOf(player.level());
        if (scripts == null) return;

        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("player", ScriptHost.EntityHandle.of(player));
        fields.put("itemStack", WorldEvents.item(item));
        scripts.queueWorldEvent(event, fields);
    }
}
//?}
