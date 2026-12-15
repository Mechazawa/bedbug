package at.ioexception.mcaddon.item;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
//? if >=26 {
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
//?}

import java.util.Locale;

/**
 * Bedrock's item lock: a stack held in the player's inventory, or in its one slot, and never dropped
 * or crafted with. Beside it, whether a stack stays with the player through death.
 *
 * Both are stored in the stack's custom data, which the game sends every client, so a client
 * refuses the same moves its server does and no prediction has to be undone.
 */
public enum ItemLock {
    INVENTORY("inventory", "lock_in_inventory"),
    SLOT("slot", "lock_in_slot");

    private static final String LOCK_KEY = "mcaddon_item_lock";
    private static final String KEEP_KEY = "mcaddon_keep_on_death";

    private final String scriptName;
    private final String commandName;

    ItemLock(String scriptName, String commandName) {
        this.scriptName = scriptName;
        this.commandName = commandName;
    }

    /** The lock a stack carries, or null for a stack that moves freely. */
    public static ItemLock tryFrom(ItemStack stack) {
        return named(stored(stack));
    }

    /** The lock a script's `ItemLockMode` or a command's `item_lock` mode names, or null for none. */
    public static ItemLock named(String name) {
        for (ItemLock lock : values()) {
            if (lock.scriptName.equals(name) || lock.commandName.equals(name)) return lock;
        }
        return null;
    }

    /** The name a script reads, `none` for no lock. */
    public static String scriptNameOf(ItemStack stack) {
        ItemLock lock = tryFrom(stack);
        return lock == null ? "none" : lock.scriptName;
    }

    /** Puts the lock on the stack, or takes any lock off it for null. */
    public static void apply(ItemLock lock, ItemStack stack) {
        store(stack, lock == null ? null : lock.scriptName, keptOnDeath(stack));
    }

    public static boolean keptOnDeath(ItemStack stack) {
        //? if >=26 {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.EMPTY)
            .copyTag().getBooleanOr(KEEP_KEY, false);
        //?} else if >=1.21 {
        /*return stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
            net.minecraft.world.item.component.CustomData.EMPTY).copyTag().getBoolean(KEEP_KEY);
        *///?} else {
        /*return stack.getTag() != null && stack.getTag().getBoolean(KEEP_KEY);
        *///?}
    }

    public static void keepOnDeath(ItemStack stack, boolean kept) {
        store(stack, stored(stack), kept);
    }

    /**
     * What a command writes after an item id to give it a lock and keep it on death, in the item
     * data spelling of this version. Empty when it carries neither.
     */
    public static String commandData(ItemLock lock, boolean kept) {
        StringBuilder data = new StringBuilder();
        if (lock != null) data.append(LOCK_KEY).append(":\"").append(lock.scriptName).append('"');
        if (kept) data.append(data.isEmpty() ? "" : ",").append(KEEP_KEY).append(":1b");
        if (data.isEmpty()) return "";
        //? if >=1.21 {
        return "custom_data={" + data + "}";
        //?} else {
        /*return "{" + data + "}";
        *///?}
    }

    /** Whether a stack under this lock may be put down in the slot. */
    private boolean mayRestIn(Slot slot, Player player) {
        return this == INVENTORY && slot.container == player.getInventory();
    }

    //? if >=26 {
    /**
     * Whether a click in a menu would take a locked stack where its lock does not let it go.
     *
     * A stack locked in the inventory may move between the player's own slots, which their own
     * inventory screen and a shift click there do, and may sit on the cursor. It may not be put in
     * any other slot (a container, a crafting grid), thrown, dropped outside the screen, or go into
     * or out of a bundle. A stack locked in its slot may not be taken from it at all.
     */
    public static boolean refusesClick(AbstractContainerMenu menu, int slotIndex, int button, ContainerInput input,
        Player player) {
        ItemStack carried = menu.getCarried();
        ItemLock carriedLock = tryFrom(carried);
        Slot slot = slotIndex >= 0 && slotIndex < menu.slots.size() ? menu.getSlot(slotIndex) : null;
        ItemStack clicked = slot == null ? ItemStack.EMPTY : slot.getItem();
        ItemLock clickedLock = tryFrom(clicked);

        return switch (input) {
            case QUICK_CRAFT -> carriedLock != null && slot != null && !carriedLock.mayRestIn(slot, player);
            case PICKUP -> slot == null ? carriedLock != null
                : clickedLock == SLOT
                    || carriedLock != null && !carriedLock.mayRestIn(slot, player)
                    || clickedLock != null && holdsItems(carried)
                    || carriedLock != null && holdsItems(clicked);
            case QUICK_MOVE -> clickedLock == SLOT || clickedLock == INVENTORY && !(menu instanceof InventoryMenu);
            case SWAP -> {
                ItemLock sourceLock = tryFrom(player.getInventory().getItem(button));
                yield clickedLock == SLOT || sourceLock == SLOT
                    || sourceLock != null && slot != null && !sourceLock.mayRestIn(slot, player);
            }
            case THROW -> clickedLock != null || slot == null && carriedLock != null;
            default -> false;
        };
    }

    private static boolean holdsItems(ItemStack stack) {
        return stack.has(DataComponents.BUNDLE_CONTENTS);
    }
    //?}

    private static String stored(ItemStack stack) {
        //? if >=26 {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.EMPTY)
            .copyTag().getStringOr(LOCK_KEY, "");
        //?} else if >=1.21 {
        /*return stack.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
            net.minecraft.world.item.component.CustomData.EMPTY).copyTag().getString(LOCK_KEY);
        *///?} else {
        /*return stack.getTag() == null ? "" : stack.getTag().getString(LOCK_KEY);
        *///?}
    }

    private static void store(ItemStack stack, String lock, boolean kept) {
        String name = lock == null ? "" : lock.toLowerCase(Locale.ROOT);
        //? if >=1.21 {
        net.minecraft.world.item.component.CustomData.update(
            net.minecraft.core.component.DataComponents.CUSTOM_DATA, stack, tag -> {
                if (name.isEmpty()) {
                    tag.remove(LOCK_KEY);
                } else {
                    tag.putString(LOCK_KEY, name);
                }
                if (kept) {
                    tag.putBoolean(KEEP_KEY, true);
                } else {
                    tag.remove(KEEP_KEY);
                }
            });
        //?} else {
        /*if (!name.isEmpty()) stack.getOrCreateTag().putString(LOCK_KEY, name);
        else if (stack.getTag() != null) stack.getTag().remove(LOCK_KEY);
        if (kept) stack.getOrCreateTag().putBoolean(KEEP_KEY, true);
        else if (stack.getTag() != null) stack.getTag().remove(KEEP_KEY);
        *///?}
    }
}
