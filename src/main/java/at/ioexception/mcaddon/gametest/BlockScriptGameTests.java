package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.block.AddonBlock;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.script.ScriptHost;
import at.ioexception.mcaddon.server.ServerSession;
import com.google.gson.JsonElement;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * Named block ticks, neighbour changes, vibration properties, `Dimension.spawnXp` and the owner of a
 * tamed animal, each read back through the test pack's `blocks.js`. Without the test pack's script
 * each test passes unasked.
 */
public final class BlockScriptGameTests {
    private static final BlockPos STAND = new BlockPos(1, 1, 1);
    private static final BlockPos TOTEM = new BlockPos(3, 1, 3);

    /** The ticks a probe takes to be delivered and answered. */
    private static final int DELIVERED = 3;

    /** The header uuid of a pack other than the test pack. */
    private static final String OTHER_PACK = "00000000-0000-4000-8000-000000000001";

    /**
     * Ticks due together fire in the order they were scheduled, each its delay after the tick it was
     * scheduled in, and the block lists, counts and refuses what Bedrock says it does.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void namedTicksFireInTheirOrderAfterTheirDelay(GameTestHelper helper) {
        Block totem = block("totem");
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null || totem == null) {
            helper.succeed();
            return;
        }
        helper.setBlock(TOTEM, totem);
        BlockPos at = helper.absolutePos(TOTEM);
        probe(helper, "tp:named_schedule", coordinates(at), player -> {
            expectTag(helper, player, "tp_named_count_3");
            expectTag(helper, player, "tp_named_has_true_false");
            expectTag(helper, player, "tp_named_list_tp:ping_5_tp:ping_3_tp:pong_3");
            expectTag(helper, player, "tp_named_long_Error");
            expectTag(helper, player, "tp_named_31_allowed");
            expectTag(helper, player, "tp_named_zero_ArgumentOutOfBoundsError");
        }, () -> helper.succeedWhen(() -> helper.assertValueEqual(heard(helper, "tp:named_ticks", at),
            List.of("tp:ping|3|true|minecraft:overworld", "tp:pong|3|true|minecraft:overworld",
                "tp:ping|5|true|minecraft:overworld"), "the named ticks the totem heard")));
    }

    /**
     * A pack lists and removes only what it scheduled at a block and counts every pack's, and a tick
     * another pack scheduled reaches the block as not its own. What waits is kept beside the world.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void aBlockCountsEveryPacksNamedTicksAndListsItsOwn(GameTestHelper helper) {
        Block totem = block("totem");
        ScriptHost scripts = ServerSession.of(helper.getLevel().getServer()).scripts();
        if (scripts == null || totem == null) {
            helper.succeed();
            return;
        }
        helper.setBlock(TOTEM, totem);
        BlockPos at = helper.absolutePos(TOTEM);
        scripts.bridge().namedTicks.schedule(Platform.idOf(helper.getLevel().dimension()).toString(),
            at.getX(), at.getY(), at.getZ(), "tp:alien", 4, OTHER_PACK);
        helper.assertTrue(saved(helper, at), "A waiting named tick is not kept beside the world.");

        probe(helper, "tp:named_mixed", coordinates(at), player -> {
            expectTag(helper, player, "tp_mixed_count_2");
            expectTag(helper, player, "tp_mixed_list_tp:kept");
            expectTag(helper, player, "tp_mixed_gone_false");
        }, () -> helper.succeedWhen(() -> {
            List<String> heard = heard(helper, "tp:named_ticks", at);
            helper.assertValueEqual(heard.size(), 2, "the number of named ticks the totem heard");
            String alien = heard.get(0);
            helper.assertTrue(alien.startsWith("tp:alien|") && alien.endsWith("|false|minecraft:overworld"),
                "Another pack's tick read as " + alien + ".");
            helper.assertValueEqual(heard.get(1), "tp:kept|6|true|minecraft:overworld", "the totem's own tick");
            helper.assertFalse(saved(helper, at), "A spent named tick is still kept beside the world.");
        }));
    }

    /** A tick outlives a change of its block's state and is forgotten once another block stands there. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void aNamedTickIsForgottenOnceItsBlockIsReplaced(GameTestHelper helper) {
        Block totem = block("totem");
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null || totem == null) {
            helper.succeed();
            return;
        }
        BlockPos turned = TOTEM;
        BlockPos replaced = TOTEM.east(2);
        helper.setBlock(turned, totem);
        helper.setBlock(replaced, totem);
        BlockPos turnedAt = helper.absolutePos(turned);
        BlockPos replacedAt = helper.absolutePos(replaced);
        ServerPlayer player = standing(helper);
        run(helper, player, "tp:named_simple", coordinates(turnedAt));
        run(helper, player, "tp:named_simple", coordinates(replacedAt));

        helper.runAfterDelay(2, () -> {
            BlockState state = helper.getBlockState(turned);
            helper.setBlock(turned, state.cycle(((AddonBlock) totem).declaredStates().get(0)));
            helper.setBlock(replaced, Blocks.STONE);
        });
        helper.runAfterDelay(3, () -> helper.setBlock(replaced, totem));
        helper.runAfterDelay(DELIVERED + 6, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            helper.assertValueEqual(heard(helper, "tp:named_ticks", turnedAt),
                List.of("tp:ping|3|true|minecraft:overworld"), "what the turned totem heard");
            helper.assertValueEqual(heard(helper, "tp:named_ticks", replacedAt), List.of(),
                "what the replaced totem heard");
            helper.succeed();
        });
    }

    /**
     * One event per tick carries each side that changed, from before its first change to after its
     * last, and only the sides `minecraft:neighbor_change` names.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 20)
    public void aNeighbourChangeCarriesEachSideFromItsFirstStateToItsLast(GameTestHelper helper) {
        Block rime = block("rime");
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null || rime == null) {
            helper.succeed();
            return;
        }
        BlockPos under = TOTEM.below();
        helper.setBlock(under, Blocks.STONE);
        helper.setBlock(TOTEM, rime);
        BlockPos at = helper.absolutePos(TOTEM);
        helper.runAfterDelay(2, () -> {
            helper.assertValueEqual(heard(helper, "tp:neighbour_changes", at), List.of(),
                "what the rime heard being placed");
            helper.setBlock(TOTEM.above(), Blocks.STONE);
            helper.setBlock(TOTEM.above(), Blocks.DIRT);
            helper.setBlock(TOTEM.above(), Blocks.DIRT);
            helper.setBlock(TOTEM.east(), Blocks.STONE);
        });
        helper.runAfterDelay(5, () -> {
            helper.assertValueEqual(heard(helper, "tp:neighbour_changes", at),
                List.of("Up:minecraft:air>minecraft:dirt"), "what the rime heard");
            helper.succeed();
        });
    }

    /** `minecraft:vibration_properties` answers from the two block tags Java reads vibrations off. */
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aBlocksVibrationPropertiesAreJavasVibrationTags(GameTestHelper helper) {
        Block rime = block("rime");
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null || rime == null) {
            helper.succeed();
            return;
        }
        BlockPos stone = TOTEM.east();
        BlockPos carpet = TOTEM.east(2);
        helper.setBlock(TOTEM, rime);
        helper.setBlock(stone, Blocks.STONE);
        helper.setBlock(carpet, BuiltInRegistries.BLOCK.getOptional(Platform.id("minecraft", "white_carpet"))
            .orElseThrow());
        ServerPlayer player = standing(helper);
        run(helper, player, "tp:vibration", coordinates(helper.absolutePos(TOTEM)));
        run(helper, player, "tp:vibration", coordinates(helper.absolutePos(stone)));
        run(helper, player, "tp:vibration", coordinates(helper.absolutePos(carpet)));
        helper.runAfterDelay(DELIVERED, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            expectTag(helper, player, "tp_vibration_true_true");
            expectTag(helper, player, "tp_vibration_none_false");
            expectTag(helper, player, "tp_vibration_true_false");
            helper.succeed();
        });
    }

    /** `Dimension.spawnXp` drops that much experience and refuses an amount outside 1 to 12000. */
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aScriptSpawnsExperienceWithinItsBounds(GameTestHelper helper) {
        BlockPos at = helper.absolutePos(TOTEM);
        probe(helper, "tp:spawn_xp", coordinates(at), player -> {
            expectTag(helper, player, "tp_xp_none_ArgumentOutOfBoundsError");
            expectTag(helper, player, "tp_xp_lot_ArgumentOutOfBoundsError");
            helper.assertValueEqual(AbacusGameTests.experienceIn(helper, new AABB(at).inflate(2)), 7,
                "the experience spawned");
        }, helper::succeed);
    }

    /**
     * A tamed wolf names the player it is tamed to, and a wild one has no `minecraft:is_tamed`. From
     * 26 a tamed horse, which Java does not count as a tamable animal, names its player too.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aTamedAnimalNamesThePlayerItIsTamedTo(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }
        ServerPlayer player = standing(helper);
        EntityType<?> wolf = BuiltInRegistries.ENTITY_TYPE.getOptional(Platform.id("minecraft", "wolf")).orElseThrow();
        TamableAnimal tame = (TamableAnimal) helper.spawn(wolf, TOTEM);
        Entity wild = helper.spawn(wolf, TOTEM.east());
        tame.tame(player);
        tame.addTag("tp_tame_wolf");
        wild.addTag("tp_wild_wolf");
        //? if >=26 {
        EntityType<?> horse =
            BuiltInRegistries.ENTITY_TYPE.getOptional(Platform.id("minecraft", "horse")).orElseThrow();
        net.minecraft.world.entity.animal.equine.AbstractHorse ridden =
            (net.minecraft.world.entity.animal.equine.AbstractHorse) helper.spawn(horse, TOTEM.west());
        ridden.tameWithName(player);
        ridden.addTag("tp_tame_horse");
        //?}
        run(helper, player, "tp:tamed", "");
        helper.runAfterDelay(DELIVERED, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            expectTag(helper, player, "tp_tame_true_true");
            expectTag(helper, player, "tp_wild_false_true");
            //? if >=26 {
            expectTag(helper, player, "tp_horse_true");
            //?}
            helper.succeed();
        });
    }

    /** What a component of the test pack heard at a block, in the order it heard it. */
    private static List<String> heard(GameTestHelper helper, String property, BlockPos at) {
        Object kept = ServerSession.of(helper.getLevel().getServer()).state().worldProperty(property);
        if (!(kept instanceof String entries) || entries.isEmpty()) return List.of();
        String prefix = at.getX() + "," + at.getY() + "," + at.getZ() + "|";
        return Arrays.stream(entries.split(";"))
            .filter(entry -> entry.startsWith(prefix))
            .map(entry -> entry.substring(prefix.length()))
            .toList();
    }

    /** Whether a named tick waiting at a block is kept in the world's add-on state. */
    private static boolean saved(GameTestHelper helper, BlockPos at) {
        JsonElement section = ServerSession.of(helper.getLevel().getServer()).state().section("namedTicks");
        if (section == null) return false;
        for (JsonElement tick : section.getAsJsonArray()) {
            var entry = tick.getAsJsonObject();
            if (entry.get("x").getAsInt() == at.getX() && entry.get("y").getAsInt() == at.getY()
                && entry.get("z").getAsInt() == at.getZ()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Runs a probe as a player standing in the test, checks what it left once it is answered, and then
     * hands over to `then`.
     */
    private static void probe(GameTestHelper helper, String id, String message, Consumer<ServerPlayer> check,
        Runnable then) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }
        ServerPlayer player = standing(helper);
        run(helper, player, id, message);
        helper.runAfterDelay(DELIVERED, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            check.accept(player);
            then.run();
        });
    }

    private static ServerPlayer standing(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos at = helper.absolutePos(STAND);
        PlatformMobs.placeAt(player, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        return player;
    }

    private static void run(GameTestHelper helper, ServerPlayer player, String id, String message) {
        BedrockLines.run(helper, PlatformCommands.commandSourceOf(player, helper.getLevel()),
            "scriptevent " + id + (message.isEmpty() ? "" : " " + message));
    }

    private static String coordinates(BlockPos at) {
        return at.getX() + " " + at.getY() + " " + at.getZ();
    }

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getOptional(Platform.id("tp", name)).orElse(null);
    }

    private static void expectTag(GameTestHelper helper, Entity entity, String tag) {
        helper.assertTrue(Platform.tagsOf(entity).contains(tag),
            "The pack's script left " + Platform.tagsOf(entity) + " rather than " + tag + ".");
    }
}
