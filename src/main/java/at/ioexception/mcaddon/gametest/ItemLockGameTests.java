package at.ioexception.mcaddon.gametest;

//? if >=26 {
import at.ioexception.mcaddon.item.ItemLock;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
//?}

/**
 * A stack a pack locked stays where its lock says: in the player's inventory, or in its one slot, and
 * a stack kept on death comes back with the player. Each test drives the menus and the death a
 * player's client and the server go through.
 */
public final class ItemLockGameTests {
    //? if >=26 {
    /** The first slot of the player's own hotbar, as a chest menu and the inventory menu number it. */
    private static final int CHEST_HOTBAR = 54;
    private static final int INVENTORY_HOTBAR = 36;
    private static final int INVENTORY_MAIN = 9;
    private static final int CRAFTING_GRID = 1;

    @GameTest()
    public void theDropKeyLeavesALockedStackInTheHand(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ItemStack stick = locked("drop key", ItemLock.INVENTORY);
        player.getInventory().setItem(0, stick.copy());
        player.getInventory().setSelectedSlot(0);

        player.drop(true);

        int dropped = droppedAround(helper, player, stick);
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.assertTrue(player.getInventory().getItem(0).is(Items.STICK) && dropped == 0,
            "The drop key should leave a locked stick in the hand, and the hand holds "
                + player.getInventory().getItem(0) + " with " + dropped + " items dropped.");
        helper.succeed();
    }

    @GameTest()
    public void aStackLockedInTheInventoryStaysOutOfOtherSlots(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        SimpleContainer chest = new SimpleContainer(27);
        ChestMenu menu = ChestMenu.threeRows(1, player.getInventory(), chest);

        ItemStack stick = locked("inventory lock", ItemLock.INVENTORY);
        menu.setCarried(stick.copy());
        menu.clicked(0, 0, ContainerInput.PICKUP, player);
        menu.clicked(-999, 0, ContainerInput.PICKUP, player);
        boolean heldOnCursor = menu.getCarried().is(Items.STICK);

        menu.clicked(CHEST_HOTBAR, 0, ContainerInput.PICKUP, player);
        boolean putInHotbar = player.getInventory().getItem(0).is(Items.STICK);
        menu.clicked(CHEST_HOTBAR, 0, ContainerInput.QUICK_MOVE, player);
        menu.clicked(1, 0, ContainerInput.SWAP, player);
        menu.clicked(CHEST_HOTBAR, 1, ContainerInput.THROW, player);

        InventoryMenu own = player.inventoryMenu;
        own.clicked(INVENTORY_HOTBAR, 0, ContainerInput.PICKUP, player);
        own.clicked(CRAFTING_GRID, 0, ContainerInput.PICKUP, player);
        boolean craftingEmpty = own.getSlot(CRAFTING_GRID).getItem().isEmpty();
        own.clicked(INVENTORY_HOTBAR, 0, ContainerInput.PICKUP, player);

        int dropped = droppedAround(helper, player, stick);
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.assertTrue(heldOnCursor, "Neither a chest nor the world should take the locked stick off the cursor.");
        helper.assertTrue(putInHotbar, "The locked stick should go down in the player's own hotbar.");
        helper.assertTrue(chest.isEmpty(), "No click should move the locked stick into the chest, which holds "
            + chest.getItem(0) + " and " + chest.getItem(1) + ".");
        helper.assertTrue(craftingEmpty, "The locked stick should stay out of the crafting grid.");
        helper.assertTrue(player.getInventory().getItem(0).is(Items.STICK) && dropped == 0,
            "The locked stick should end in the hotbar with nothing dropped, and the hotbar holds "
                + player.getInventory().getItem(0) + " with " + dropped + " items dropped.");
        helper.succeed();
    }

    @GameTest()
    public void aStackLockedInItsSlotStaysInIt(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Inventory inventory = player.getInventory();
        ItemStack stick = locked("slot lock", ItemLock.SLOT);
        inventory.setItem(INVENTORY_MAIN, stick.copy());
        InventoryMenu menu = player.inventoryMenu;

        menu.clicked(INVENTORY_MAIN, 0, ContainerInput.PICKUP, player);
        boolean cursorEmpty = menu.getCarried().isEmpty();
        menu.clicked(INVENTORY_MAIN, 0, ContainerInput.QUICK_MOVE, player);
        menu.clicked(INVENTORY_MAIN, 0, ContainerInput.SWAP, player);
        menu.clicked(INVENTORY_MAIN, 1, ContainerInput.THROW, player);
        inventory.setItem(2, new ItemStack(Items.DIRT));
        menu.setCarried(new ItemStack(Items.DIRT));
        menu.clicked(INVENTORY_MAIN, 0, ContainerInput.PICKUP, player);

        int dropped = droppedAround(helper, player, stick);
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.assertTrue(cursorEmpty, "A click should not pick up a stick locked in its slot.");
        helper.assertTrue(inventory.getItem(INVENTORY_MAIN).is(Items.STICK) && dropped == 0,
            "The stick locked in its slot should stay there, and the slot holds "
                + inventory.getItem(INVENTORY_MAIN) + " with " + dropped + " items dropped.");
        helper.succeed();
    }

    @GameTest()
    public void aStackKeptOnDeathComesBackWithThePlayer(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ItemStack kept = new ItemStack(Items.BOOK);
        ItemLock.keepOnDeath(kept, true);
        player.getInventory().setItem(3, kept);
        player.getInventory().setItem(4, new ItemStack(Items.DIRT));

        player.die(player.damageSources().generic());
        ServerPlayer respawned = helper.makeMockServerPlayerInLevel();
        respawned.restoreFrom(player, false);

        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.getLevel().getServer().getPlayerList().remove(respawned);
        helper.assertTrue(player.getInventory().getItem(4).isEmpty(),
            "Death should drop the dirt nothing keeps, and left " + player.getInventory().getItem(4) + ".");
        helper.assertTrue(respawned.getInventory().getItem(3).is(Items.BOOK),
            "The respawned player should hold the book kept on death in its slot, and holds "
                + respawned.getInventory().getItem(3) + ".");
        helper.assertTrue(respawned.getInventory().getItem(4).isEmpty(),
            "The dropped dirt should not come back, and the slot holds " + respawned.getInventory().getItem(4) + ".");
        helper.succeed();
    }

    /**
     * A locked stick named for its test. Every mock player joins at the world's spawn, so the items
     * lying around one are any test's; the name tells this test's stick from the rest.
     */
    private static ItemStack locked(String test, ItemLock lock) {
        ItemStack stack = new ItemStack(Items.STICK);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(test));
        ItemLock.apply(lock, stack);
        return stack;
    }

    private static int droppedAround(GameTestHelper helper, ServerPlayer player, ItemStack stick) {
        Component name = stick.get(DataComponents.CUSTOM_NAME);
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(3),
            dropped -> name.equals(dropped.getItem().get(DataComponents.CUSTOM_NAME))).size();
    }
    //?}
}
