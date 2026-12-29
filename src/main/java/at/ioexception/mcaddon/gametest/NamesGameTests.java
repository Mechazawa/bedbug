package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.bedrock.behaviour.TradeTable;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformLoot;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.server.ServerSession;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.core.Holder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/**
 * The game's own items and blocks named the way Bedrock spells them, across every path a pack names
 * one by: a script, a function, a loot table and a recipe.
 *
 * Each of the four is the test pack's own, and each names something Bedrock and Java spell
 * differently: `golden_rail` is Java's powered rail, `lit_pumpkin` its jack o'lantern, `record_13`
 * its thirteenth music disc and `muttonRaw` its mutton. A name Java's parser has not got costs a
 * function or a loot table whole, so what is asserted is what each one hands out. With no pack
 * installed there is nothing to ask, and each test succeeds without asserting.
 */
public final class NamesGameTests {
    /** Inside the 8x8x8 the empty structure covers, clear of its edges. */
    private static final BlockPos STAND = new BlockPos(1, 2, 1);

    /**
     * A script reads a powered rail as `minecraft:golden_rail` and places `minecraft:lit_pumpkin`.
     *
     * The pack's script answers `/scriptevent "tp:names"` by placing a pumpkin it resolved under
     * Bedrock's id above the position, and a gold block above that only when the block at the
     * position read back under Bedrock's id.
     */
    @GameTest()
    public void aScriptNamesTheGamesOwnBlocksTheWayBedrockDoes(GameTestHelper helper) {
        if (!packLoaded() || ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        helper.setBlock(STAND.below(), Blocks.STONE);
        helper.setBlock(STAND, Blocks.POWERED_RAIL);
        BlockPos at = helper.absolutePos(STAND);
        BedrockLines.run(helper, "scriptevent tp:names " + at.getX() + " " + at.getY() + " " + at.getZ());

        helper.succeedWhen(() -> {
            helper.assertBlockPresent(Blocks.JACK_O_LANTERN, STAND.above());
            helper.assertBlockPresent(Blocks.GOLD_BLOCK, STAND.above(2));
        });
    }

    /**
     * A trade names `minecraft:birch_log:2`, as the wandering trader's own table does, and Bedrock
     * ignores the number on a flat id. The item is birch logs and nothing is reported. A potion's
     * number is a variant Java keeps in the stack: Mojang's wandering trader sells
     * `minecraft:potion:8`, the eight minute invisibility potion, and the stack carries it. A number
     * no Java potion answers to is reported.
     */
    @GameTest()
    public void aTradeItemsDataValueOnAPotionIsAnsweredAndOnAFlatIdIgnored(GameTestHelper helper) {
        int before = tradeItemReports();
        Entity trader = Platform.mockPlayer(helper);
        RandomSource random = helper.getLevel().getRandom();

        ItemStack logs = new TradeTable.TradeItem("minecraft:birch_log:2", 1, List.of(), null)
            .build(random, trader).stack();
        helper.assertTrue(logs.is(Items.BIRCH_LOG), "The flat id with a number is " + logs);
        helper.assertTrue(tradeItemReports() == before, "The ignored number was reported");

        ItemStack invisibility = new TradeTable.TradeItem("minecraft:potion:8", 1, List.of(), null)
            .build(random, trader).stack();
        helper.assertTrue(invisibility.is(Items.POTION)
            && invisibility.get(DataComponents.POTION_CONTENTS).is(Potions.LONG_INVISIBILITY),
            "Potion 8 came out as " + invisibility);

        ItemStack nightVision = new TradeTable.TradeItem("minecraft:potion:5", 1, List.of(), null)
            .build(random, trader).stack();
        helper.assertTrue(nightVision.get(DataComponents.POTION_CONTENTS).is(Potions.NIGHT_VISION),
            "Potion 5 came out as " + nightVision);
        helper.assertTrue(tradeItemReports() == before, "An answered potion was reported");

        JsonElement rolled = JsonParser.parseString(
            "{\"function\": \"random_aux_value\", \"values\": {\"min\": 5, \"max\": 5}}");
        ItemStack picked = new TradeTable.TradeItem("minecraft:splash_potion", 1, List.of(rolled), null)
            .build(random, trader).stack();
        helper.assertTrue(picked.is(Items.SPLASH_POTION)
            && picked.get(DataComponents.POTION_CONTENTS).is(Potions.NIGHT_VISION),
            "A rolled value of 5 came out as " + picked);

        new TradeTable.TradeItem("minecraft:potion:2", 1, List.of(), null).build(random, trader);
        helper.assertTrue(tradeItemReports() > before, "The unanswered number was not reported");
        helper.succeed();
    }

    /**
     * A loot table's data values on the items whose variant Java keeps in the stack, and on a spawn
     * egg, which Java made one item per mob. A potion naming no kind is the water bottle.
     */
    @GameTest()
    public void aLootTableDropsTheVariantsItsDataValuesName(GameTestHelper helper) {
        if (!packLoaded()) {
            helper.succeed();
            return;
        }

        List<ItemStack> rolled = PlatformLoot.rollLoot(helper.getLevel(), Platform.id("tp", "variants"),
            Platform.mockPlayer(helper));
        helper.assertTrue(rolled.stream().anyMatch(stack -> stack.is(Items.POTION)
            && stack.get(DataComponents.POTION_CONTENTS).is(Potions.NIGHT_VISION)),
            "No night vision potion in " + rolled);
        helper.assertTrue(rolled.stream().anyMatch(stack -> stack.is(Items.SPLASH_POTION)
            && stack.get(DataComponents.POTION_CONTENTS).is(Potions.WATER)),
            "No water splash bottle in " + rolled);
        helper.assertTrue(rolled.stream().anyMatch(stack -> stack.is(Items.LINGERING_POTION)
            && stack.get(DataComponents.POTION_CONTENTS).customEffects().stream()
                .anyMatch(effect -> effect.getEffect().is(MobEffects.WITHER)
                    && effect.getDuration() == 800)),
            "No potion of decay in " + rolled);
        helper.assertTrue(rolled.stream().anyMatch(stack -> stack.is(Items.TIPPED_ARROW)
            && stack.get(DataComponents.POTION_CONTENTS).is(Potions.NIGHT_VISION)),
            "No night vision arrow in " + rolled);
        helper.assertTrue(rolled.stream().anyMatch(stack -> stack.is(Items.GOAT_HORN)
            && String.valueOf(stack.get(DataComponents.INSTRUMENT)).contains("sing_goat_horn")),
            "No sing goat horn in " + rolled);
        helper.assertTrue(rolled.stream().anyMatch(stack -> stack.is(Items.COW_SPAWN_EGG)),
            "No cow spawn egg in " + rolled);
        helper.assertTrue(rolled.stream().anyMatch(stack -> stack.is(Items.SUSPICIOUS_STEW)
            && stack.get(DataComponents.SUSPICIOUS_STEW_EFFECTS).effects().stream()
                .anyMatch(entry -> entry.effect().is(MobEffects.BLINDNESS))),
            "No blindness stew in " + rolled);
        helper.succeed();
    }

    /** A recipe whose result names a potion by data value crafts it with the potion inside. */
    @GameTest()
    public void aRecipeResultTakesThePotionItsDataValueNames(GameTestHelper helper) {
        if (!packLoaded()) {
            helper.succeed();
            return;
        }

        ItemStack made = PlatformLoot.crafted(helper.getLevel(), List.of(new ItemStack(Items.STICK),
            new ItemStack(Items.GLASS_BOTTLE)));
        helper.assertTrue(made.is(Items.POTION)
            && made.get(DataComponents.POTION_CONTENTS).is(Potions.NIGHT_VISION),
            "A stick and a bottle crafted into " + made);
        helper.succeed();
    }

    /** An ingredient naming a potion by data value takes that potion and no other. */
    @GameTest()
    public void aRecipeIngredientTakesOnlyThePotionItsDataValueNames(GameTestHelper helper) {
        if (!packLoaded()) {
            helper.succeed();
            return;
        }

        ItemStack night = potion(Potions.NIGHT_VISION);
        ItemStack water = potion(Potions.WATER);
        ServerLevel level = helper.getLevel();
        helper.assertTrue(PlatformLoot.crafted(level, List.of(night)).is(Items.SOUL_LANTERN),
            "A night vision potion crafted into " + PlatformLoot.crafted(level, List.of(night)));
        helper.assertTrue(PlatformLoot.crafted(level, List.of(water)).isEmpty(),
            "A water bottle crafted into " + PlatformLoot.crafted(level, List.of(water)));
        helper.succeed();
    }

    private static ItemStack potion(Holder<Potion> kind) {
        ItemStack stack = new ItemStack(Items.POTION);
        stack.set(DataComponents.POTION_CONTENTS, new PotionContents(kind));
        return stack;
    }

    private static int tradeItemReports() {
        return ActiveAddons.gaps().gaps().stream().filter(line -> line.contains("trade item"))
            .mapToInt(line -> Integer.parseInt(line.substring(line.lastIndexOf(" x") + 2))).sum();
    }

    /** A run cleared by another run of the same tick never fires. */
    @GameTest()
    public void aRunClearedDuringThePumpDoesNotFire(GameTestHelper helper) {
        if (!packLoaded() || ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        helper.setBlock(STAND, Blocks.STONE);
        BlockPos at = helper.absolutePos(STAND);
        BedrockLines.run(helper, "scriptevent tp:cleared " + at.getX() + " " + at.getY() + " " + at.getZ());

        helper.runAfterDelay(5, () -> {
            helper.assertBlockPresent(Blocks.STONE, STAND);
            helper.succeed();
        });
    }

    /**
     * A function naming items and blocks by Bedrock's ids loads and places the Java ones.
     *
     * `give @p record_13`, `setblock ~ ~ ~ golden_rail` and a block written with Bedrock's states
     * are each a line Java's parser refuses as written, and a function holding one is never loaded
     * at all. Nobody is there to be given the disc, so the line is proven by the function loading,
     * and `FunctionsTest` holds the Java line it becomes.
     */
    @GameTest()
    public void aFunctionLoadsAndPlacesTheBlocksBedrocksIdsName(GameTestHelper helper) {
        if (!packLoaded()) {
            helper.succeed();
            return;
        }

        helper.setBlock(STAND.below(), Blocks.STONE);
        BlockPos at = helper.absolutePos(STAND);
        // A function runs through the game's own command path, which is the one that can run one.
        MinecraftServer server = helper.getLevel().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
            "execute positioned " + at.getX() + " " + at.getY() + " " + at.getZ() + " run function tp:names");

        helper.assertBlockPresent(Blocks.POWERED_RAIL, STAND);
        helper.assertBlockPresent(block("red_wool"), STAND.above());
        helper.succeed();
    }

    /** A loot table naming Bedrock's ids, and a data value beside one, drops the Java items. */
    @GameTest()
    public void aLootTableDropsTheItemsBedrocksIdsName(GameTestHelper helper) {
        if (!packLoaded()) {
            helper.succeed();
            return;
        }

        List<ItemStack> rolled = PlatformLoot.rollLoot(helper.getLevel(), Platform.id("tp", "names"),
            Platform.mockPlayer(helper));
        for (String wanted : List.of("powered_rail", "mutton", "red_wool")) {
            helper.assertTrue(rolled.stream().anyMatch(stack -> stack.is(item(wanted))),
                "tp:names dropped no " + wanted + ", it dropped " + rolled + ".");
        }
        helper.succeed();
    }

    /** A recipe naming Bedrock's ids crafts the Java item out of the Java ingredient. */
    @GameTest()
    public void aRecipeCraftsTheItemsBedrocksIdsName(GameTestHelper helper) {
        if (!packLoaded()) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        ItemStack made = PlatformLoot.crafted(level, List.of(new ItemStack(item("powered_rail"))));
        helper.assertTrue(made.is(item("jack_o_lantern")),
            "A powered rail crafted into " + made + " rather than the jack o'lantern tp:lantern_from_rail names.");
        helper.succeed();
    }

    private static boolean packLoaded() {
        return AddonEntities.typeOf("tp:ember") != null;
    }

    private static Item item(String name) {
        return BuiltInRegistries.ITEM.getOptional(Platform.id("minecraft", name)).orElseThrow();
    }

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getOptional(Platform.id("minecraft", name)).orElseThrow();
    }
}
