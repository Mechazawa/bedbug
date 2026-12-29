package at.ioexception.mcaddon.gametest;

//? if >=26 {
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.server.RecipeMenu;
import at.ioexception.mcaddon.server.ServerSession;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * What a pack's script hears of a player crafting and moving items on the cursor, and what it reads
 * through the recipe components of a stonecutter and a crafter.
 *
 * Each test clicks a menu the way the server handles a client's click, and the test pack's
 * `craft.js` tags the player with what each event and component said. With no pack script loaded
 * each test succeeds without asserting.
 */
public final class CraftGameTests {
    private static final BlockPos STAND = new BlockPos(1, 2, 1);
    private static final BlockPos BLOCK = new BlockPos(2, 2, 1);

    /** Long enough for the after events a click queued to have been delivered. */
    private static final int DELIVERED = 3;

    private static final String BRICKS = "minecraft:stone_bricks_from_stone_stonecutting";

    /** Taking a crafting table's result is one craft at that table, and the result goes onto the cursor. */
    @GameTest()
    public void aCraftingTableTakeIsHeardWithItsBlock(GameTestHelper helper) {
        withMenu(helper, Blocks.CRAFTING_TABLE, (player, menu) -> {
            menu.getSlot(1).set(new ItemStack(Items.OAK_LOG));
            menu.clicked(0, 0, ContainerInput.PICKUP, player);
            menu.clicked(10, 0, ContainerInput.PICKUP, player);
        }, List.of("tp_craft_oak_planks_4_crafting_table", "tp_crafts_1", "tp_grab_oak_planks_4",
            "tp_release_oak_planks_4"), List.of("tp_craft_at_stonecutter", "tp_craft_a_stick", "tp_craft_by_crafter"));
    }

    /** A shift click crafting three times over is three crafts, each of one result. */
    @GameTest()
    public void aShiftClickCraftsEachResultOnce(GameTestHelper helper) {
        withMenu(helper, Blocks.CRAFTING_TABLE, (player, menu) -> {
            menu.getSlot(1).set(new ItemStack(Items.OAK_LOG, 3));
            menu.clicked(0, 0, ContainerInput.QUICK_MOVE, player);
        }, List.of("tp_craft_oak_planks_4_crafting_table", "tp_crafts_3"),
            List.of("tp_crafts_4", "tp_grab_oak_planks_4"));
    }

    /** The player's own grid crafts at no block, and the item and player filters pick the craft out. */
    @GameTest()
    public void theInventoryGridCraftsAtNoBlock(GameTestHelper helper) {
        withMenu(helper, null, (player, menu) -> {
            player.addTag("tp_crafter");
            menu.getSlot(1).set(new ItemStack(Items.OAK_PLANKS));
            menu.getSlot(3).set(new ItemStack(Items.OAK_PLANKS));
            menu.clicked(0, 0, ContainerInput.PICKUP, player);
        }, List.of("tp_craft_stick_4_none", "tp_craft_a_stick", "tp_craft_by_crafter"),
            List.of("tp_craft_at_stonecutter"));
    }

    /** A stonecutter's take names the stonecutter by Bedrock's id, and a filter naming Java's id lets it through. */
    @GameTest()
    public void aStonecutterTakeIsHeardThroughItsBlockFilter(GameTestHelper helper) {
        withMenu(helper, Blocks.STONECUTTER, (player, menu) -> {
            menu.getSlot(0).set(new ItemStack(Items.STONE));
            RecipeMenu.tryFrom(menu).select(player, helper.getLevel(), BRICKS);
            menu.clicked(1, 0, ContainerInput.PICKUP, player);
        }, List.of("tp_craft_stone_bricks_1_stonecutter_block", "tp_craft_at_stonecutter"), List.of());
    }

    /**
     * Half a stack, one put down, the rest put back, a swap and a drag over three slots: the cursor
     * events carry what moved each time.
     */
    @GameTest()
    public void theCursorHearsWhatEachClickMoved(GameTestHelper helper) {
        withMenu(helper, null, (player, menu) -> {
            menu.getSlot(36).set(new ItemStack(Items.DIRT, 10));
            menu.getSlot(10).set(new ItemStack(Items.STONE, 3));
            menu.clicked(36, 1, ContainerInput.PICKUP, player);
            menu.clicked(9, 1, ContainerInput.PICKUP, player);
            menu.clicked(36, 0, ContainerInput.PICKUP, player);
            menu.clicked(36, 0, ContainerInput.PICKUP, player);
            menu.clicked(10, 0, ContainerInput.PICKUP, player);
            menu.clicked(-999, 0, ContainerInput.QUICK_CRAFT, player);
            List.of(11, 12, 13).forEach(slot -> menu.clicked(slot, 1, ContainerInput.QUICK_CRAFT, player));
            menu.clicked(-999, 2, ContainerInput.QUICK_CRAFT, player);
        }, List.of("tp_grab_dirt_5", "tp_release_dirt_1", "tp_release_dirt_4", "tp_grab_dirt_9",
            "tp_release_dirt_9", "tp_grab_stone_3", "tp_release_stone_3"), List.of());
    }

    /**
     * A stonecutter's context takes an input, lists and picks the recipe the pack names, refuses one
     * it cannot make and a slot it has not got, and stops being valid once the menu closes.
     */
    @GameTest()
    public void aStonecutterContextPicksTheRecipeAPackNames(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        ServerPlayer player = open(helper, Blocks.STONECUTTER);
        helper.setBlock(BLOCK.below(), Blocks.STONE);
        BlockPos at = helper.absolutePos(BLOCK);
        probe(helper, player, "tp:craft_context " + at.getX() + " " + at.getY() + " " + at.getZ());
        helper.runAfterDelay(DELIVERED, () -> {
            helper.assertTrue(player.containerMenu.getSlot(1).getItem().is(Items.STONE_BRICKS),
                "The stonecutter offers " + player.containerMenu.getSlot(1).getItem() + " rather than stone bricks.");
            player.closeContainer();
            probe(helper, player, "tp:craft_context_closed");
            helper.runAfterDelay(DELIVERED, () -> {
                finish(helper, player, List.of("tp_context_players_1", "tp_context_slots_1",
                    "tp_context_input_stone_2", "tp_context_offers_bricks_true", "tp_context_output_before_none",
                    "tp_context_output_stone_bricks", "tp_context_refused_InvalidRecipeError_true",
                    "tp_context_slot_refused_ArgumentOutOfBoundsError", "tp_context_valid_true",
                    "tp_context_on_stone_true", "tp_context_closed_false"), List.of());
            });
        });
    }

    /** A crafter's inputs are filled and locked through the processing component, which names its output. */
    @GameTest()
    public void aCrafterTakesItsInputsAndNamesWhatTheyMake(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        ServerPlayer player = standing(helper);
        helper.setBlock(BLOCK, Blocks.CRAFTER);
        BlockPos at = helper.absolutePos(BLOCK);
        probe(helper, player, "tp:crafter " + at.getX() + " " + at.getY() + " " + at.getZ());
        helper.runAfterDelay(DELIVERED, () -> finish(helper, player, List.of("tp_crafter_slots_9",
            "tp_crafter_middle_false", "tp_crafter_input_oak_planks", "tp_crafter_output_stick_4",
            "tp_crafter_filled_true", "tp_crafter_refused_ArgumentOutOfBoundsError"), List.of()));
    }

    /** Opens a menu at the block, or uses the player's own inventory with none, clicks it and reads the tags. */
    private static void withMenu(GameTestHelper helper, Block block,
        BiConsumer<ServerPlayer, AbstractContainerMenu> clicks, List<String> expected,
        List<String> absent) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        ServerPlayer player = block == null ? standing(helper) : open(helper, block);
        clicks.accept(player, player.containerMenu);
        helper.runAfterDelay(DELIVERED, () -> finish(helper, player, expected, absent));
    }

    private static ServerPlayer standing(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos stand = helper.absolutePos(STAND);
        PlatformMobs.placeAt(player, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 0f, 0f);
        return player;
    }

    private static ServerPlayer open(GameTestHelper helper, Block block) {
        ServerPlayer player = standing(helper);
        helper.setBlock(BLOCK, block);
        BlockPos at = helper.absolutePos(BLOCK);
        player.openMenu(helper.getLevel().getBlockState(at).getMenuProvider(helper.getLevel(), at));
        return player;
    }

    private static void probe(GameTestHelper helper, ServerPlayer player, String event) {
        BedrockLines.run(helper, PlatformCommands.commandSourceOf(player, helper.getLevel()), "scriptevent " + event);
    }

    private static void finish(GameTestHelper helper, ServerPlayer player, List<String> expected, List<String> absent) {
        helper.getLevel().getServer().getPlayerList().remove(player);
        Consumer<String> present = tag -> helper.assertTrue(Platform.tagsOf(player).contains(tag),
            "The pack's script left " + Platform.tagsOf(player) + " without " + tag + ".");
        expected.forEach(present);
        absent.forEach(tag -> helper.assertFalse(Platform.tagsOf(player).contains(tag),
            "The pack's script left " + tag + " among " + Platform.tagsOf(player) + "."));
        helper.succeed();
    }
}
//?}
