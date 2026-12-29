package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.item.ItemLock;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.EntityPropertySync;
import at.ioexception.mcaddon.state.AddonState;
import at.ioexception.mcaddon.server.ServerSession;
import at.ioexception.mcaddon.state.WorldAddonList;
import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Either;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.VarInt;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.zombie.ZombieVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.entity.npc.villager.VillagerDataHolder;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.waypoints.TrackedWaypoint;
import net.minecraft.world.waypoints.TrackedWaypointManager;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * What the test pack's own script reads back about the world when a player runs one of its probes.
 *
 * Each probe is a script event the pack's script answers by tagging whoever ran it, so the whole
 * path is under test: the module exporting the name, the script calling it, the bridge carrying the
 * call across and the game doing what was asked. With no pack script loaded each test succeeds
 * without asserting.
 */
public final class ScriptGameTests {
    /** Inside the 8x8x8 the empty structure covers, clear of its edges. */
    private static final BlockPos STAND = new BlockPos(1, 2, 1);

    /** The platform's floor, which the older versions place one block higher. */
    //? if >=26 {
    private static final int FLOOR = 0;
    //?} else {
    /*private static final int FLOOR = 1;
    *///?}

    /** Standing on the platform's floor. */
    private static final BlockPos ON_FLOOR = new BlockPos(1, FLOOR + 1, 1);

    /** The test pack's script module, whose folder under `config/` is its own. */
    private static final String SCRIPT_MODULE = "6d1f3b52-8c4e-4a7d-9e21-5b0c7f3a9d14";

    /** Long enough for a script event and the world events it raises to have been delivered. */
    private static final int DELIVERED = 3;

    /**
     * A player's fog stack answers a script that pushes, pops and removes layers on it.
     *
     * The pack's fog goes on twice, once under a tag of the pack's own and once under none, which
     * Bedrock files as `untagged`; popping the tag takes off the one layer carrying it.
     */
    @GameTest()
    public void aPlayersFogStackAnswersTheScriptStackingIt(GameTestHelper helper) {
        probe(helper, "tp:fog", "", player -> {
            expectTag(helper, player, "tp:fog_pushed_0_1_probe+untagged");
            expectTag(helper, player, "tp:fog_popped_tp:dusk_1");
            expectTag(helper, player, "tp:fog_left_0");
        });
    }

    /**
     * A script's clone keeps what its filter names and a move leaves the place it moved from empty.
     *
     * The row is a stone with a dirt block east of it. Copying it with a filter naming stone puts
     * the stone two blocks up and nothing beside it, and moving the whole row puts both four blocks
     * up and leaves air where they were.
     */
    @GameTest(structure = "mcaddon:platform")
    public void aScriptClonesWhatItsFilterKeepsAndMovesTheRest(GameTestHelper helper) {
        BlockPos stone = ON_FLOOR;
        BlockPos dirt = ON_FLOOR.east();
        helper.setBlock(stone, Blocks.STONE);
        helper.setBlock(dirt, Blocks.DIRT);
        BlockPos at = helper.absolutePos(stone);

        probe(helper, "tp:clone", at.getX() + " " + at.getY() + " " + at.getZ(), player -> {
            helper.assertBlockPresent(Blocks.STONE, stone.above(2));
            helper.assertBlockPresent(Blocks.AIR, dirt.above(2));
            helper.assertBlockPresent(Blocks.STONE, stone.above(4));
            helper.assertBlockPresent(Blocks.DIRT, dirt.above(4));
            helper.assertBlockPresent(Blocks.AIR, stone);
            helper.assertBlockPresent(Blocks.AIR, dirt);
        });
    }

    /**
     * A script reads `config/` as `/reloadconfig` last left it: the default folder's variable, the
     * module folder's variable over the default's, and a secret by its name alone.
     *
     * The greeting and the secret are new on every run, so a script still reading what it read as it
     * started cannot name them.
     */
    @GameTest()
    public void aScriptReadsTheConfigReloadconfigLastRead(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        String greeting = "greeting" + System.nanoTime();
        String token = "hidden" + System.nanoTime();
        Path config = FabricLoader.getInstance().getGameDir().resolve("config");
        write(config.resolve("default/variables.json"), "{\"tp_shared\": \"default\", \"tp_greeting\": \"default\"}");
        write(config.resolve(SCRIPT_MODULE + "/variables.json"), "{\"tp_greeting\": \"" + greeting + "\"}");
        write(config.resolve(SCRIPT_MODULE + "/secrets.json"), "{\"tp_token\": \"" + token + "\"}");
        // Typed by the console: an owner's command does not read with a function's authority.
        helper.getLevel().getServer().getCommands().performPrefixedCommand(
            helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput(), "bedrock reloadconfig");

        probe(helper, "tp:config", "", player -> {
            expectTag(helper, player, "tp:config_default_" + greeting);
            expectTag(helper, player, "tp:dedicated_false");
            expectTag(helper, player, "tp:secret_tp_token_true");
            helper.assertTrue(Platform.tagsOf(player).stream().anyMatch(tag -> tag.startsWith("tp:secret_shown_"))
                    && Platform.tagsOf(player).stream().noneMatch(tag -> tag.contains(token)),
                "The pack's script left " + Platform.tagsOf(player) + ", which should show the secret and not "
                    + token + ".");
        });
    }

    /**
     * A script taking an entity off one minecart and putting it in another in the same tick seats
     * it, the way Villager News moves a villager onto a seat of its own and back. Java holds a rider
     * back for three seconds after it last got off; `addRider` asks only the vehicle.
     */
    @GameTest()
    public void aScriptMovesAPigFromOneMinecartToAnotherAtOnce(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }
        Entity from = placed(helper, "minecart", STAND);
        Entity to = placed(helper, "minecart", STAND.east(2));
        Entity pig = placed(helper, "pig", STAND);
        helper.assertTrue(PlatformMobs.mount(pig, from), "A pig could not board a minecart.");

        BedrockLines.run(helper, PlatformCommands.commandSourceOf(pig, helper.getLevel()), "scriptevent tp:reseat");
        helper.runAfterDelay(DELIVERED, () -> {
            helper.assertTrue(Platform.tagsOf(pig).contains("tp:reseated_true"), "The script's addRider answered "
                + Platform.tagsOf(pig) + " for a pig it had just taken off a minecart.");
            helper.assertTrue(pig.getVehicle() == to, "The pig rides " + pig.getVehicle()
                + " where the script moved it to the other minecart.");
            helper.succeed();
        });
    }

    /**
     * A pack holds a speaking villager still by teleporting it onto where it stands every tick, and
     * that teleport leaves a rider in its minecart.
     */
    @GameTest()
    public void aScriptHoldingARiderInPlaceLeavesItSeated(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }
        Entity cart = placed(helper, "minecart", STAND);
        Entity pig = placed(helper, "pig", STAND);
        helper.assertTrue(PlatformMobs.mount(pig, cart), "A pig could not board a minecart.");

        BedrockLines.run(helper, PlatformCommands.commandSourceOf(pig, helper.getLevel()), "scriptevent tp:hold");
        helper.runAfterDelay(DELIVERED, () -> {
            helper.assertTrue(pig.getVehicle() == cart, "The pig rides " + pig.getVehicle()
                + " after the script teleported it onto where it sat.");
            helper.succeed();
        });
    }

    private static Entity placed(GameTestHelper helper, String name, BlockPos where) {
        Entity entity = PlatformMobs.createMob(BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", name)).orElseThrow(), helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        PlatformMobs.placeAt(entity, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        helper.getLevel().addFreshEntity(entity);
        return entity;
    }

    /** A script asks a sign and an axe about Bedrock's item tags and reads them back by Bedrock's names. */
    @GameTest()
    public void aScriptAsksItemsAboutBedrocksTags(GameTestHelper helper) {
        probe(helper, "tp:item_tags", "", player -> List.of("sign_is_sign_true", "sign_is_axe_false",
            "axe_is_axe_true", "axe_is_tool_true", "axe_listed_true")
            .forEach(answer -> expectTag(helper, player, "tp_itemtag_" + answer)));
    }

    /** A script makes a player an operator and takes it away, and each second try is refused. */
    @GameTest()
    public void aScriptMakesAndUnmakesAnOperator(GameTestHelper helper) {
        probe(helper, "tp:operator", "", player -> {
            expectTag(helper, player, "tp:op_done");
            expectTag(helper, player, "tp:op_again_PlayerAlreadyOpError");
            expectTag(helper, player, "tp:deop_done");
            expectTag(helper, player, "tp:deop_again_CannotDeopPlayerError");
            helper.assertFalse(PlatformCommands.isOperator(helper.getLevel().getServer(), player),
                "The player the script made an operator and unmade is an operator still.");
        });
    }

    /** A row of three blocks hands back its first block as the nearest to it and its last as farthest. */
    @GameTest()
    public void aVolumeHandsBackItsNearestAndFarthestPositions(GameTestHelper helper) {
        probe(helper, "tp:row", "", player -> expectTag(helper, player, "tp:row_0_2"));
    }

    /**
     * A block tells a script what a note block plays off it, and keeps nothing a block entity of its
     * own would. Stone carries the bass drum and plays nothing under a note block.
     */
    @GameTest(structure = "mcaddon:platform")
    public void aBlockAnswersWhatANoteBlockPlaysOffIt(GameTestHelper helper) {
        helper.setBlock(ON_FLOOR, Blocks.STONE);
        BlockPos stone = helper.absolutePos(ON_FLOOR);
        probe(helper, "tp:block", stone.getX() + " " + stone.getY() + " " + stone.getZ(), player -> {
            expectTag(helper, player, "tp:plays_note.bd_note.none");
            expectTag(helper, player, "tp:keeps_nothing");
        });
    }

    /** A Vector3 stored as a dynamic property comes back as a Vector3, and a string stays a string. */
    @GameTest(structure = "mcaddon:platform")
    public void aVectorDynamicPropertyComesBackAsAVector(GameTestHelper helper) {
        probe(helper, "tp:vector_property", "", player -> {
            expectTag(helper, player, "tp:vector_object_1_2.5_-3");
            expectTag(helper, player, "tp:text_string");
        });
    }

    /** A lamp carrying a store hands it to the lamp placed from it. */
    @GameTest(structure = "mcaddon:platform")
    public void aBlockPlacedFromAnItemKeepsTheStoreTheItemCarried(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null
            || BuiltInRegistries.ITEM.getOptional(Platform.id("tp", "lamp")).isEmpty()) {
            helper.succeed();
            return;
        }

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos stand = helper.absolutePos(STAND);
        PlatformMobs.placeAt(player, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 0f, 0f);
        BedrockLines.run(helper, PlatformCommands.commandSourceOf(player, helper.getLevel()),
            "scriptevent tp:carry_store");
        helper.runAfterDelay(DELIVERED, () -> {
            net.minecraft.world.item.ItemStack lamp = player.getInventory().getItem(0);
            BlockPos at = helper.absolutePos(ON_FLOOR.east(2));
            BlockPos floor = at.below();
            BlockHitResult onFloor = new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, floor, false);
            ((BlockItem) lamp.getItem()).place(
                new BlockPlaceContext(player, InteractionHand.MAIN_HAND, lamp, onFloor));
            BedrockLines.run(helper, PlatformCommands.commandSourceOf(player, helper.getLevel()),
                "scriptevent tp:placed_store " + at.getX() + " " + at.getY() + " " + at.getZ());
            helper.runAfterDelay(DELIVERED, () -> {
                helper.getLevel().getServer().getPlayerList().remove(player);
                List.of("tp_store_held_9", "tp_store_stone_false", "tp_store_placed_9")
                    .forEach(tag -> expectTag(helper, player, tag));
                helper.succeed();
            });
        });
    }

    /**
     * The test pack's game test drives a simulated player across its floor, through a block and into
     * a pig, and the player is gone once the run has its verdict.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 200)
    public void aSimulatedPlayerDoesWhatItsTestAsks(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        BlockPos stand = helper.absolutePos(new BlockPos(1, 1, 1));
        List<String> ran = BedrockCommandGameTests.typed(helper, "execute positioned " + stand.getX() + " "
            + stand.getY() + " " + stand.getZ() + " run gametest run tp:simulated");
        helper.succeedWhen(() -> {
            helper.assertTrue(ran.contains("tp:simulated passed."), "The simulated player's test said " + ran);
            helper.assertTrue(helper.getLevel().getServer().getPlayerList().getPlayerByName("Simmy") == null,
                "The simulated player stayed after its test.");
        });
    }

    /**
     * The test pack's game test navigates a simulated player round a wall and up a step, after a pig
     * and along a route, each along a path Java's ground path finder planned.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 500)
    public void aSimulatedPlayerNavigatesRoundAWall(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        BlockPos stand = helper.absolutePos(new BlockPos(1, 1, 1));
        List<String> ran = BedrockCommandGameTests.typed(helper, "execute positioned " + stand.getX() + " "
            + stand.getY() + " " + stand.getZ() + " run gametest run tp:navigating");
        helper.succeedWhen(() -> helper.assertTrue(ran.contains("tp:navigating passed."),
            "The navigating player's test said " + ran));
    }

    /** A Java player is always on a keyboard and a mouse. */
    @GameTest(structure = "mcaddon:platform")
    public void aPlayersInputModeIsTheKeyboardAndMouse(GameTestHelper helper) {
        probe(helper, "tp:input_mode", "", player -> expectTag(helper, player, "tp_input_KeyboardAndMouse"));
    }

    /**
     * A script reads a component an entity carries in a group that is on: the saddler's saddlebag
     * is a horse inventory and the gilled ember holds two seconds of air.
     */
    @GameTest()
    public void aScriptReadsAComponentAGroupBrought(GameTestHelper helper) {
        AddonEntity saddler = BehaviourGameTests.spawn(helper, "tp:saddler", STAND.east());
        AddonEntity ember = BehaviourGameTests.spawn(helper, "tp:ember", STAND.west());
        if (saddler == null || ember == null) {
            helper.succeed();
            return;
        }

        EntityEvents.trigger(saddler, "tp:saddler_saddlebag", null);
        EntityEvents.trigger(ember, "tp:ember_grow_gills", null);
        probe(helper, "tp:group_components", "", player -> {
            expectTag(helper, player, "tp_group_container_horse");
            expectTag(helper, player, "tp_group_breath_2");
        });
    }

    /**
     * A script's `lockMode` and `keepOnDeath`, set on a stack and on a slot, reach the stack in the
     * player's inventory and read back.
     */
    @GameTest()
    public void aScriptLocksAStackAndKeepsItOnDeath(GameTestHelper helper) {
        probe(helper, "tp:item_lock", "", player -> {
            expectTag(helper, player, "tp:lock_book_inventory_true");
            expectTag(helper, player, "tp:lock_stick_slot_false");
            ItemStack book = player.getInventory().getItem(0);
            ItemStack stick = player.getInventory().getItem(1);
            helper.assertTrue(ItemLock.tryFrom(book) == ItemLock.INVENTORY && ItemLock.keptOnDeath(book),
                "The book should be locked in the inventory and kept on death, and is " + book + ".");
            helper.assertTrue(ItemLock.tryFrom(stick) == ItemLock.SLOT && !ItemLock.keptOnDeath(stick),
                "The stick should be locked in its slot and not kept on death, and is " + stick + ".");
        });
    }

    /**
     * Every callback `runTimeout` and `runInterval` queued runs once it is due, whatever the others
     * cost: Bedrock gives only `runJob` a time slice. A timeout queued behind an interval that takes
     * longer than that slice on every run still runs on its tick.
     */
    @GameTest()
    public void aTimeoutRunsOnItsTickBehindASlowInterval(GameTestHelper helper) {
        probe(helper, "tp:behind_a_hog", "", player -> expectTag(helper, player, "tp:ran_behind_a_hog"));
    }

    /** Each error Bedrock throws with data on it carries that data: a reason, a page, an entity. */
    @GameTest(structure = "mcaddon:platform")
    public void anErrorCarriesWhatBedrockPutsOnIt(GameTestHelper helper) {
        probe(helper, "tp:errors", "", player -> List.of(
            "tp_err_bare_NoNamespace", "tp_err_missing_enum_EnumDependencyMissing",
            "tp_err_twice_AlreadyRegistered", "tp_err_page_BookPageContentError_ExceedsMaxPageLength_3",
            "tp_err_pages_BookError_ExceedsMaxPages", "tp_err_filled_3_true", "tp_err_title_ExceedsTitleLength",
            "tp_err_event_bare_NoNamespace", "tp_err_event_game_DisallowedNamespace", "tp_err_late_RegistryInvalid",
            "tp_err_gone_InvalidEntityError_minecraft_pig_true").forEach(tag -> expectTag(helper, player, tag)));
    }

    /**
     * A script reads the behaviour pack's server sound definitions through the registry, whole and
     * through a filter on each field, every word compared without case.
     */
    @GameTest()
    public void aScriptReadsTheServerSoundDefinitions(GameTestHelper helper) {
        probe(helper, "tp:sound_definitions", "", player -> {
            List.of("all_3", "long_1", "short_1", "calm_1", "titled_1", "kind_2")
                .forEach(count -> expectTag(helper, player, "tp:sounddefs_" + count));
            expectTag(helper, player, "tp:sounddef_chime_1_SpriteChime_calm,short_chime");
        });
    }

    /**
     * A sound whose definition gives it a second of game time is half way through after ten ticks
     * and over after twenty, counted on the server's clock, and raises `soundCompleted` then.
     */
    @GameTest(maxTicks = 60)
    public void aSoundWithADurationRunsOutOnTheServerClock(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        CommandSourceStack source = PlatformCommands.commandSourceOf(listener.player(), helper.getLevel());
        BedrockLines.run(helper, source, "scriptevent tp:sound_play");
        helper.runAfterDelay(10, () -> {
            BedrockLines.run(helper, source, "scriptevent tp:sound_check");
            helper.assertFalse(Platform.tagsOf(listener.player()).contains("tp:sound_completed_chime_false"),
                "The chime completed half way through its second.");
        });
        helper.runAfterDelay(30, () -> BedrockLines.run(helper, source, "scriptevent tp:sound_check"));
        helper.runAfterDelay(30 + DELIVERED, () -> {
            listener.leave();
            expectTag(helper, listener.player(), "tp:sound_duration_1_true");
            expectTag(helper, listener.player(), "tp:sound_check_true_midway");
            expectTag(helper, listener.player(), "tp:sound_check_false_end");
            expectTag(helper, listener.player(), "tp:sound_completed_chime_false");
            helper.succeed();
        });
    }

    /**
     * A sound a script stops is stopped on the client of every player it was sent to, is no longer
     * active and never raises `soundCompleted`.
     */
    @GameTest(maxTicks = 60)
    public void aStoppedSoundStopsOnItsClientsAndNeverCompletes(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        BedrockLines.run(helper, PlatformCommands.commandSourceOf(listener.player(), helper.getLevel()),
            "scriptevent tp:sound_stop");
        helper.runAfterDelay(30, () -> {
            listener.leave();
            expectTag(helper, listener.player(), "tp:sound_stopped_false_false");
            // A chime another test plays where this player hears it is stopped on this client too.
            helper.assertTrue(listener.stopped().stream().filter("tp:sprite.chime"::equals).count() >= 2,
                "The player's client was told to stop " + listener.stopped() + " rather than both chimes.");
            helper.assertFalse(Platform.tagsOf(listener.player()).stream()
                    .anyMatch(tag -> tag.startsWith("tp:sound_completed_stopped")),
                "A stopped chime raised soundCompleted.");
            helper.succeed();
        });
    }

    /**
     * A broadcast sound whose definition states a `broadcast_range` of three reaches a player a
     * block away and not one six blocks away, where Java's own reach would carry it.
     */
    @GameTest()
    public void aBroadcastSoundCarriesOnlyAsFarAsItsDefinitionSays(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        BedrockLines.run(helper, PlatformCommands.commandSourceOf(listener.player(), helper.getLevel()),
            "scriptevent tp:sound_broadcast");
        helper.runAfterDelay(DELIVERED, () -> {
            listener.leave();
            AABB near = listener.player().getBoundingBox().inflate(2.5);
            helper.assertTrue(listener.heard("tp:wand.hit", near).size() == 1,
                "The hit a block away never reached the player.");
            helper.assertTrue(listener.heard("tp:wand.hit", near.inflate(8)).size() == 1,
                "The hit six blocks away reached the player past its broadcast range.");
            helper.succeed();
        });
    }

    /** The pack's own lamp asks for a store, which `minecraft:dynamic_properties` writes into. */
    @GameTest(structure = "mcaddon:platform")
    public void aBlockKeepingAStoreKeepsWhatAScriptPutsInIt(GameTestHelper helper) {
        net.minecraft.world.level.block.Block lamp = BuiltInRegistries.BLOCK
            .getOptional(Platform.id("tp", "lamp")).orElse(null);
        if (lamp == null) {
            helper.succeed();
            return;
        }

        helper.setBlock(ON_FLOOR, lamp.defaultBlockState());
        BlockPos at = helper.absolutePos(ON_FLOOR);
        probe(helper, "tp:block", at.getX() + " " + at.getY() + " " + at.getZ(),
            player -> expectTag(helper, player, "tp:keeps_7"));
    }

    /**
     * A full player mends from its food on its own, which the pack's script hears as a heal.
     *
     * From 26.4 that mending never passes through `heal`, so this is the hook on the other path.
     */
    @GameTest()
    public void aScriptHearsAPlayerMendFromItsFood(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.setHealth(player.getMaxHealth() / 2);
        player.getFoodData().setFoodLevel(FULL);
        player.getFoodData().setSaturation(FULL);
        for (int tick = 0; tick < MEND_TICKS; tick++) player.getFoodData().tick(player);
        helper.runAfterDelay(DELIVERED, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            helper.assertTrue(player.getHealth() > player.getMaxHealth() / 2, "The player did not mend from its food.");
            helper.assertTrue(Platform.tagsOf(player).contains("tp:mended"),
                "The pack's script never heard a player mend from its food.");
            helper.succeed();
        });
    }

    private static final int FULL = 20;
    /** Java mends a full player every ten ticks. */
    private static final int MEND_TICKS = 11;

    /**
     * A script hears a wolf being tamed and may refuse to let another be.
     *
     * The pack refuses to let anything carrying `tp:untameable` be tamed and tags whatever a player
     * tamed, so one of the two wolves ends up tame and tagged and the other neither.
     */
    @GameTest()
    public void aScriptHearsATameAndMayRefuseOne(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        TamableAnimal willing = wolf(helper);
        TamableAnimal unwilling = wolf(helper);
        unwilling.addTag("tp:untameable");
        willing.tame(player);
        unwilling.tame(player);
        helper.runAfterDelay(DELIVERED, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            helper.assertTrue(willing.isTame(), "A wolf nothing refused to have tamed was not tamed.");
            helper.assertTrue(Platform.tagsOf(willing).contains("tp:tamed_by_a_player"),
                "The pack's script never heard a wolf being tamed.");
            helper.assertFalse(unwilling.isTame(),
                "The pack's script refused a tame and the wolf was tamed anyway.");
            helper.succeed();
        });
    }

    /**
     * A script hears a player crouch and stand up again.
     *
     * A crouch is found by comparing the player against the tick before, so the player stands for a
     * few ticks first: one already crouching when first looked at has done nothing to report.
     */
    @GameTest()
    public void aScriptHearsAPlayerCrouchAndStand(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        helper.runAfterDelay(DELIVERED, () -> player.setShiftKeyDown(true));
        helper.runAfterDelay(DELIVERED * 2, () -> player.setShiftKeyDown(false));
        helper.runAfterDelay(DELIVERED * 3, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            expectTag(helper, player, "tp:crouched");
            expectTag(helper, player, "tp:stood_up");
            helper.succeed();
        });
    }

    /**
     * Using an item reaches the custom component it names as a key of its own, with its parameters.
     *
     * `tp:tally` writes `tp:counting` the way a pack does from 1.21.90, and the pack's script tags
     * whoever used the item with the step the item gave the component.
     */
    @GameTest()
    public void anItemsOwnComponentRunsWithItsParameters(GameTestHelper helper) {
        net.minecraft.world.item.Item tally = BuiltInRegistries.ITEM
            .getOptional(Platform.id("tp", "tally")).orElse(null);
        if (tally == null || ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        net.minecraft.world.item.ItemStack held = new net.minecraft.world.item.ItemStack(tally);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, held);
        held.use(helper.getLevel(), player, net.minecraft.world.InteractionHand.MAIN_HAND);
        helper.getLevel().getServer().getPlayerList().remove(player);
        expectTag(helper, player, "tp:counted_3");
        helper.succeed();
    }

    /**
     * A villager taking a job raises the `minecraft:become_*` event Bedrock's villager raises, and
     * answers a script with the numbers Bedrock's `villager_v2` states its job and its biome by.
     *
     * The villager becomes a snowy farmer, which Bedrock numbers 1 and 4, and its face is one of six
     * whatever it is. The pack's script tags it with the event and with what each component read
     * when the event reached it.
     */
    @GameTest()
    public void aVillagerTakingAJobTellsTheScriptWhatItBecame(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", "villager")).orElseThrow();
        Villager villager = (Villager) PlatformMobs.createMob(type, helper.getLevel());
        BlockPos at = helper.absolutePos(STAND);
        PlatformMobs.placeAt(villager, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        villager.setNoAi(true);
        helper.getLevel().addFreshEntity(villager);

        helper.runAfterDelay(1, () -> villager.setVillagerData(snowyFarmer(villager, helper.getLevel())));
        helper.runAfterDelay(1 + DELIVERED, () -> {
            expectTag(helper, villager, "tp:become_farmer");
            expectTag(helper, villager, "tp:variant_1");
            expectTag(helper, villager, "tp:mark_variant_4");
            helper.assertTrue(Platform.tagsOf(villager).stream().anyMatch(tag -> tag.matches("tp:skin_id_[0-5]")),
                "The pack's script read no skin between 0 and 5 off the villager: " + Platform.tagsOf(villager));
            helper.succeed();
        });
    }

    /**
     * A villager born of a spawn egg used on another reaches a pack's script as born and young, which
     * is all a pack drawing its own villager has to choose the young model by.
     */
    @GameTest()
    public void aVillagerFromASpawnEggIsBornYoung(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", "villager")).orElseThrow();
        Villager parent = (Villager) PlatformMobs.createMob(type, helper.getLevel());
        BlockPos at = helper.absolutePos(STAND);
        PlatformMobs.placeAt(parent, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        parent.setNoAi(true);
        helper.getLevel().addFreshEntity(parent);

        // What SpawnEggItem.spawnOffspringFromSpawnEgg does with an egg used on a villager.
        Villager young = parent.getBreedOffspring(helper.getLevel(), parent);
        young.setBaby(true);
        young.setNoAi(true);
        PlatformMobs.placeAt(young, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        helper.getLevel().addFreshEntity(young);

        helper.runAfterDelay(DELIVERED, () -> {
            expectTag(helper, young, "tp:born_young");
            helper.assertFalse(Platform.tagsOf(parent).contains("tp:born_young"),
                "The villager the egg was used on reached the script as born young.");
            helper.succeed();
        });
    }

    /**
     * A villager's job reaches a pack's script as the families Bedrock's villager states for it: a
     * jobless one is `unskilled`, a nitwit `nitwit`, and a farmer `farmer` and `peasant`, while a
     * jobless zombie villager is `unskilled` and no `peasant`. A pack choosing between a trade and a
     * refusal by these families greets every jobless villager as a trader when they are missing.
     */
    @GameTest()
    public void aVillagersFamiliesNameItsJob(GameTestHelper helper) {
        Villager jobless = villager(helper, "villager", new BlockPos(3, 2, 1));
        Villager nitwit = villager(helper, "villager", new BlockPos(1, 2, 3));
        Villager farmer = villager(helper, "villager", new BlockPos(3, 2, 3));
        ZombieVillager zombie = villager(helper, "zombie_villager", new BlockPos(4, 2, 2));
        helper.runAfterDelay(1, () -> {
            zombie.setVillagerData(withProfession(zombie, helper.getLevel(), VillagerProfession.NONE));
            nitwit.setVillagerData(withProfession(nitwit, helper.getLevel(), VillagerProfession.NITWIT));
            farmer.setVillagerData(withProfession(farmer, helper.getLevel(), VillagerProfession.FARMER));
        });
        helper.runAfterDelay(2, () -> probe(helper, "tp:families", "", player -> {
            expectTag(helper, jobless, "tp:family_unskilled");
            expectTag(helper, jobless, "tp:family_peasant");
            expectTag(helper, nitwit, "tp:family_nitwit");
            expectTag(helper, farmer, "tp:family_farmer");
            expectTag(helper, farmer, "tp:family_peasant");
            expectTag(helper, zombie, "tp:family_unskilled");
            helper.assertFalse(Platform.tagsOf(farmer).contains("tp:family_unskilled"),
                "A farmer reads as jobless: " + Platform.tagsOf(farmer));
            helper.assertFalse(Platform.tagsOf(zombie).contains("tp:family_peasant"),
                "A zombie villager carries the living villager's trade: " + Platform.tagsOf(zombie));
        }));
    }

    /**
     * A villager's families follow its job from the moment it changes, also on one whose families
     * were asked for under its old job.
     */
    @GameTest()
    public void aVillagerTakingAJobTakesItsFamiliesAtOnce(GameTestHelper helper) {
        Villager villager = villager(helper, "villager", new BlockPos(3, 2, 1));
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(at.ioexception.mcaddon.bedrock.behaviour.Families.of(villager).contains("unskilled"),
                "A jobless villager is not unskilled.");
            villager.setVillagerData(withProfession(villager, helper.getLevel(), VillagerProfession.FARMER));
            java.util.Set<String> farmer = at.ioexception.mcaddon.bedrock.behaviour.Families.of(villager);
            helper.assertTrue(farmer.contains("farmer") && !farmer.contains("unskilled"),
                "A villager that became a farmer reads as " + farmer + ".");
            helper.succeed();
        });
    }

    /**
     * A cured zombie villager keeps its job, as Bedrock's `villager_v2` takes the zombie's profession
     * group in `minecraft:entity_transformed`, and a cured nitwit is jobless, which that event names no
     * group for. Both keep the zombie's biome. Neither has traded or holds a job site, which Java alone
     * takes a job away for. The script reads the job, the biome and the zombie's skin the moment the
     * villager arrives. The world's add-on list turns Bedrock behaviour for vanilla on.
     */
    @GameTest(maxTicks = 100)
    public void aCuredZombieVillagerKeepsItsJob(GameTestHelper helper) {
        ZombieVillager farmer = zombieVillager(helper, STAND, VillagerProfession.FARMER);
        ZombieVillager nitwit = zombieVillager(helper, STAND.east(3), VillagerProfession.NITWIT);
        helper.runAfterDelay(1, () -> cure(helper, true, farmer, nitwit));
        helper.runAfterDelay(60, () -> {
            Villager curedFarmer = curedAt(helper, farmer);
            Villager curedNitwit = curedAt(helper, nitwit);
            helper.assertTrue(curedFarmer.getVillagerData().profession().is(VillagerProfession.FARMER),
                "A cured farmer is now " + curedFarmer.getVillagerData().profession() + ".");
            helper.assertTrue(curedFarmer.getVillagerData().type().is(VillagerType.SNOW),
                "A cured snowy farmer comes from " + curedFarmer.getVillagerData().type() + ".");
            helper.assertTrue(curedNitwit.getVillagerData().profession().is(VillagerProfession.NONE),
                "A cured nitwit is now " + curedNitwit.getVillagerData().profession() + ".");
            if (ServerSession.of(helper.getLevel().getServer()).scripts() != null) {
                expectTag(helper, curedFarmer, "tp:spawned_variant_1");
                expectTag(helper, curedFarmer, "tp:spawned_mark_variant_4");
                helper.assertFalse(Platform.tagsOf(curedFarmer).contains("tp:become_unskilled"),
                    "A cured farmer told the script it lost its job: " + Platform.tagsOf(curedFarmer));
                expectTag(helper, curedNitwit, "tp:spawned_variant_0");
                // Java copies the zombie's tags onto the villager, so one skin among them is the same face.
                for (Villager cured : List.of(curedFarmer, curedNitwit)) {
                    List<String> skins = Platform.tagsOf(cured).stream()
                        .filter(tag -> tag.startsWith("tp:spawned_skin_id_")).toList();
                    helper.assertTrue(skins.size() == 1,
                        "A cured villager read another skin than the zombie villager it was: " + skins);
                }
            }
            helper.succeed();
        });
    }

    /**
     * With Bedrock behaviour for vanilla off, which is a world's default, a cure is Java's own: the
     * farmer, which never traded and holds no job site, loses its job and the nitwit stays a nitwit.
     */
    @GameTest(maxTicks = 100)
    public void aCureWithoutBedrockBehaviourForVanillaIsJavas(GameTestHelper helper) {
        ZombieVillager farmer = zombieVillager(helper, STAND, VillagerProfession.FARMER);
        ZombieVillager nitwit = zombieVillager(helper, STAND.east(3), VillagerProfession.NITWIT);
        helper.runAfterDelay(1, () -> cure(helper, false, farmer, nitwit));
        helper.runAfterDelay(60, () -> {
            Villager curedFarmer = curedAt(helper, farmer);
            Villager curedNitwit = curedAt(helper, nitwit);
            helper.assertTrue(curedFarmer.getVillagerData().profession().is(VillagerProfession.NONE),
                "A cured farmer kept its job as " + curedFarmer.getVillagerData().profession() + ".");
            helper.assertTrue(curedNitwit.getVillagerData().profession().is(VillagerProfession.NITWIT),
                "A cured nitwit is now " + curedNitwit.getVillagerData().profession() + ".");
            helper.succeed();
        });
    }

    /**
     * A Java villager is given a face only while a pack of the active set names `skin_id`, so a game
     * whose add-ons never read it stores nothing about its villagers and sends nothing about them.
     */
    @GameTest()
    public void aVillagerHasAFaceOnlyWhileAPackReadsIt(GameTestHelper helper) {
        AddonSet active = ActiveAddons.active();
        Villager unread;
        try {
            EntityPropertySync.follow(AddonSet.EMPTY);
            unread = villager(helper, "villager", STAND);
        } finally {
            EntityPropertySync.follow(active);
        }
        Villager read = villager(helper, "villager", STAND.east(3));
        AddonState state = ServerSession.stateOf(unread);
        helper.assertTrue(state.properties(unread.getUUID()).isEmpty(),
            "A villager was given " + state.properties(unread.getUUID()) + " while no pack reads it.");
        if (active.names("skin_id")) {
            helper.assertTrue(ServerSession.stateOf(read).property(read.getUUID(), "skin_id") != null,
                "A villager was given no face while a pack reads it.");
        }
        helper.succeed();
    }

    /** Cures the zombie villagers in a world whose add-on list has Bedrock behaviour for vanilla `on`. */
    private static void cure(GameTestHelper helper, boolean on, ZombieVillager... zombies) {
        WorldAddonList world = ActiveAddons.world();
        helper.assertTrue(ActiveAddons.isActive(world.resolve(ActiveAddons.installed())),
            "The server's add-on list does not play the active set, so opening it again would change the set.");
        ActiveAddons.open(world.withBedrockForVanilla(on));
        try {
            for (ZombieVillager zombie : zombies) cure(helper, zombie);
        } finally {
            ActiveAddons.open(world);
        }
    }

    private static ZombieVillager zombieVillager(GameTestHelper helper, BlockPos relative,
        net.minecraft.resources.ResourceKey<VillagerProfession> profession) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", "zombie_villager")).orElseThrow();
        ZombieVillager zombie = (ZombieVillager) PlatformMobs.createMob(type, helper.getLevel());
        BlockPos at = helper.absolutePos(relative);
        PlatformMobs.placeAt(zombie, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        zombie.setPersistenceRequired();
        zombie.setVillagerData(withProfession(zombie, helper.getLevel(), profession)
            .withType(helper.getLevel().registryAccess(), VillagerType.SNOW));
        //? if >=26.2 {
        zombie.setVillagerDataFinalized(true);
        //?}
        zombie.addTag("tp_cured_" + zombie.getUUID());
        helper.getLevel().addFreshEntity(zombie);
        return zombie;
    }

    /** What `ZombieVillager.tick` does once the conversion a golden apple started has run its time. */
    private static void cure(GameTestHelper helper, ZombieVillager zombie) {
        try {
            var finish = ZombieVillager.class.getDeclaredMethod("finishConversion", ServerLevel.class);
            finish.setAccessible(true);
            finish.invoke(zombie, helper.getLevel());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /** The villager the zombie villager became, which Java gives the zombie's tags. */
    private static Villager curedAt(GameTestHelper helper, ZombieVillager zombie) {
        String mark = "tp_cured_" + zombie.getUUID();
        return helper.getLevel().getEntitiesOfClass(Villager.class, helper.getBounds().inflate(8))
            .stream().filter(villager -> Platform.tagsOf(villager).contains(mark)).findFirst()
            .orElseThrow(() -> new IllegalStateException("No villager was cured."));
    }

    private static <T extends Entity> T villager(GameTestHelper helper, String name, BlockPos relative) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(Platform.id("minecraft", name)).orElseThrow();
        @SuppressWarnings("unchecked")
        T villager = (T) PlatformMobs.createMob(type, helper.getLevel());
        BlockPos at = helper.absolutePos(relative);
        PlatformMobs.placeAt(villager, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        ((Mob) villager).setNoAi(true);
        // A mock player in a far test counts as the nearest player, which despawns a monster by distance.
        ((Mob) villager).setPersistenceRequired();
        helper.getLevel().addFreshEntity(villager);
        return villager;
    }

    //? if >=1.21.5 {
    private static VillagerData withProfession(VillagerDataHolder villager, ServerLevel level,
        net.minecraft.resources.ResourceKey<VillagerProfession> profession) {
        return villager.getVillagerData().withProfession(level.registryAccess(), profession);
    }
    //?} else {
    /*private static VillagerData withProfession(VillagerDataHolder villager, ServerLevel level,
        VillagerProfession profession) {
        return villager.getVillagerData().setProfession(profession);
    }
    *///?}

    /**
     * A young villager and a young rabbit two ticks from grown each raise the event Bedrock's own
     * entity file names for growing up, and the script reads each grown when it arrives.
     */
    @GameTest()
    public void aYoungVanillaMobGrowingUpTellsTheScript(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        AgeableMob villager = youngster(helper, "villager", STAND);
        AgeableMob rabbit = youngster(helper, "rabbit", STAND.east(2));
        helper.runAfterDelay(1, () -> {
            helper.assertTrue(Platform.tagsOf(villager).stream().noneMatch(tag -> tag.startsWith("tp:heard_")),
                "A young villager told the script it grew up before it had: " + Platform.tagsOf(villager));
        });
        helper.runAfterDelay(4 + DELIVERED, () -> {
            expectTag(helper, villager, "tp:heard_ageable_grow_up");
            expectTag(helper, villager, "tp:grown_when_heard");
            expectTag(helper, rabbit, "tp:heard_grow_up");
            helper.succeed();
        });
    }

    private static AgeableMob youngster(GameTestHelper helper, String name, BlockPos where) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(Platform.id("minecraft", name)).orElseThrow();
        AgeableMob mob = (AgeableMob) PlatformMobs.createMob(type,
            helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        PlatformMobs.placeAt(mob, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        mob.setNoAi(true);
        mob.setAge(-3);
        helper.getLevel().addFreshEntity(mob);
        return mob;
    }

    private static VillagerData snowyFarmer(Villager villager, ServerLevel level) {
        //? if >=1.21.5 {
        return villager.getVillagerData().withProfession(level.registryAccess(), VillagerProfession.FARMER)
            .withType(level.registryAccess(), VillagerType.SNOW);
        //?} else {
        /*return villager.getVillagerData().setProfession(VillagerProfession.FARMER).setType(VillagerType.SNOW);
        *///?}
    }

    private static TamableAnimal wolf(GameTestHelper helper) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", "wolf")).orElseThrow();
        ServerLevel level = helper.getLevel();
        Entity wolf = PlatformMobs.createMob(type, level);
        BlockPos at = helper.absolutePos(STAND);
        PlatformMobs.placeAt(wolf, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        level.addFreshEntity(wolf);
        return (TamableAnimal) wolf;
    }

    /**
     * Runs one of the pack's probes as a player standing in the test, then checks what it left.
     *
     * The player is taken out of the world again whatever the checks find, so no later test meets a
     * stranger in the player list.
     */
    private static void probe(GameTestHelper helper, String id, String message,
        Consumer<ServerPlayer> check) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos at = helper.absolutePos(STAND);
        PlatformMobs.placeAt(player, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        try {
            BedrockLines.run(helper, PlatformCommands.commandSourceOf(player, helper.getLevel()),
                "scriptevent " + id + (message.isEmpty() ? "" : " " + message));
        } catch (RuntimeException failed) {
            helper.getLevel().getServer().getPlayerList().remove(player);
            throw failed;
        }
        helper.runAfterDelay(DELIVERED, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            check.accept(player);
            helper.succeed();
        });
    }

    private static void write(Path file, String json) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, json);
        } catch (IOException unwritable) {
            throw new UncheckedIOException(unwritable);
        }
    }

    //? if >=26 {
    /**
     * Mojang's own behaviour files raise events on the game's mobs, and a pack's script hears them
     * as `dataDrivenEntityTrigger`. Each is raised where Java does the same thing: a villager made
     * by a structure, a trader's llama, a mob converted into another, a raider celebrating and a
     * sheep sheared. Each mob made in some other way hears nothing.
     */
    @GameTest()
    public void theGamesOwnMobsRaiseTheEventsBedrocksFilesGiveThem(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        Villager fromVillage = villager(helper, "villager", new BlockPos(1, 2, 1));
        Villager placed = villager(helper, "villager", new BlockPos(3, 2, 1));
        net.minecraft.world.entity.animal.equine.TraderLlama llama = villager(helper, "trader_llama",
            new BlockPos(5, 2, 1));
        net.minecraft.world.entity.animal.equine.TraderLlama wild = villager(helper, "trader_llama",
            new BlockPos(1, 2, 3));
        Villager converting = villager(helper, "villager", new BlockPos(3, 2, 3));
        net.minecraft.world.entity.raid.Raider raider = villager(helper, "pillager", new BlockPos(5, 2, 3));
        net.minecraft.world.entity.animal.sheep.Sheep sheep = villager(helper, "sheep", new BlockPos(1, 2, 5));
        net.minecraft.world.entity.animal.sheep.Sheep unsheared = villager(helper, "sheep", new BlockPos(3, 2, 5));

        helper.runAfterDelay(1, () -> {
            fromVillage.finalizeSpawn(level, level.getCurrentDifficultyAt(fromVillage.blockPosition()),
                net.minecraft.world.entity.EntitySpawnReason.STRUCTURE, null);
            placed.finalizeSpawn(level, level.getCurrentDifficultyAt(placed.blockPosition()),
                net.minecraft.world.entity.EntitySpawnReason.COMMAND, null);
            llama.finalizeSpawn(level, level.getCurrentDifficultyAt(llama.blockPosition()),
                net.minecraft.world.entity.EntitySpawnReason.EVENT, null);
            wild.finalizeSpawn(level, level.getCurrentDifficultyAt(wild.blockPosition()),
                net.minecraft.world.entity.EntitySpawnReason.NATURAL, null);
            Villager witchless = converting;
            // 26.2 moved the vanilla entity types out of the class that builds them.
            //? if >=26.2 {
            var zombieVillager = net.minecraft.world.entity.EntityTypes.ZOMBIE_VILLAGER;
            //?} else {
            /*var zombieVillager = EntityType.ZOMBIE_VILLAGER;
            *///?}
            witchless.convertTo(zombieVillager,
                net.minecraft.world.entity.ConversionParams.single(witchless, true, true), ignored -> { });
            raider.setCelebrating(true);
            sheep.shear(level, net.minecraft.sounds.SoundSource.PLAYERS,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SHEARS));
        });
        helper.runAfterDelay(1 + DELIVERED, () -> {
            expectTag(helper, fromVillage, "tp:heard_spawn_from_village");
            expectTag(helper, llama, "tp:heard_from_wandering_trader");
            expectTag(helper, raider, "tp:heard_start_celebrating");
            expectTag(helper, sheep, "tp:heard_on_sheared");
            helper.assertTrue(Platform.tagsOf(placed).stream().noneMatch(tag -> tag.startsWith("tp:heard_")),
                "A villager no structure made heard " + Platform.tagsOf(placed) + ".");
            helper.assertTrue(Platform.tagsOf(wild).stream().noneMatch(tag -> tag.startsWith("tp:heard_")),
                "A llama no trader made heard " + Platform.tagsOf(wild) + ".");
            helper.assertTrue(Platform.tagsOf(unsheared).stream().noneMatch(tag -> tag.startsWith("tp:heard_")),
                "A sheep nobody sheared heard " + Platform.tagsOf(unsheared) + ".");
            long transformed = level.getEntitiesOfClass(net.minecraft.world.entity.monster.zombie.ZombieVillager.class,
                helper.getBounds())
                .stream().filter(found -> Platform.tagsOf(found).contains("tp:heard_entity_transformed")).count();
            helper.assertTrue(transformed == 1, "The mob a villager was converted into heard no transformation.");
            helper.succeed();
        });
    }

    /**
     * A bred mob arrives to a pack's script as born and one placed in the world as spawned. Neither
     * is loaded: `entityLoad` is for an entity read back from storage.
     */
    @GameTest()
    public void aBredAnimalIsBornToTheScript(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        net.minecraft.world.entity.animal.cow.Cow mother = villager(helper, "cow", new BlockPos(1, 2, 1));
        net.minecraft.world.entity.animal.cow.Cow father = villager(helper, "cow", new BlockPos(2, 2, 1));
        net.minecraft.world.entity.animal.cow.Cow placed = villager(helper, "cow", new BlockPos(5, 2, 5));
        helper.runAfterDelay(1, () -> mother.spawnChildFromBreeding(level, father));
        helper.runAfterDelay(1 + DELIVERED, () -> {
            expectTag(helper, placed, "tp:cow_cause_Spawned");
            java.util.List<net.minecraft.world.entity.animal.cow.Cow> calves = level.getEntitiesOfClass(
                net.minecraft.world.entity.animal.cow.Cow.class, helper.getBounds(), calf -> calf.isBaby());
            helper.assertTrue(calves.size() == 1, "Breeding made " + calves.size() + " calves.");
            expectTag(helper, calves.get(0), "tp:cow_cause_Born");
            helper.assertFalse(Platform.tagsOf(placed).contains("tp:cow_load_seen"),
                "A cow placed in the world was reported to the script as loaded.");
            helper.assertFalse(Platform.tagsOf(calves.get(0)).contains("tp:cow_load_seen"),
                "A calf bred in the world was reported to the script as loaded.");
            helper.succeed();
        });
    }

    /**
     * The groups an event of the pack's own adds reach its script as the event's modifiers.
     */
    @GameTest()
    public void anEventTellsTheScriptWhichGroupsItChanged(GameTestHelper helper) {
        EntityType<?> type = at.ioexception.mcaddon.registry.AddonEntities.typeOf("tp:ember");
        if (type == null || ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        Entity ember = PlatformMobs.createMob(type, helper.getLevel());
        BlockPos spot = helper.absolutePos(STAND);
        PlatformMobs.placeAt(ember, spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0f, 0f);
        helper.getLevel().addFreshEntity(ember);
        helper.runAfterDelay(1, () -> at.ioexception.mcaddon.server.EntityEvents.trigger(
            ember, "tp:ember_saddle", null));
        helper.runAfterDelay(1 + DELIVERED, () -> {
            expectTag(helper, ember, "tp:modifier_added_tp:ember_saddled");
            helper.succeed();
        });
    }
    //?}

    /**
     * A mob picking an item up raises both pickup events, each naming the item the way Bedrock does
     * and heard only by a listener whose `itemFilter` takes it, and a refusal leaves the item lying.
     *
     * The script hears iron swords and refuses diamond ones, so the husk taking a golden sword is
     * tagged by nobody.
     */
    @GameTest(maxTicks = PICKUP_TICKS)
    public void aMobPickingAnItemUpIsHeardThroughTheItemFilter(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        Mob iron = looter(helper, STAND, Items.IRON_SWORD);
        Mob gold = looter(helper, STAND.east(3), Items.GOLDEN_SWORD);
        Mob diamond =
            looter(helper, STAND.south(3), Items.DIAMOND_SWORD);
        helper.succeedWhen(() -> {
            expectTag(helper, iron, "tp:taking_iron_sword");
            expectTag(helper, iron, "tp:took_iron_sword_1");
            helper.assertTrue(gold.getMainHandItem().is(Items.GOLDEN_SWORD),
                "The husk never picked the golden sword up.");
            helper.assertTrue(Platform.tagsOf(gold).stream().noneMatch(tag -> tag.startsWith("tp:t")),
                "The script heard a golden sword through its filter: " + Platform.tagsOf(gold) + ".");
            helper.assertTrue(diamond.getMainHandItem().isEmpty(), "The script refused a diamond sword it took.");
        });
    }

    private static final int PICKUP_TICKS = 60;

    /** A husk that picks loot up, standing on the item the test hands it. */
    private static Mob looter(GameTestHelper helper, BlockPos where, Item item) {
        Mob husk = villager(helper, "husk", where);
        husk.setCanPickUpLoot(true);
        helper.spawnItem(item, where);
        return husk;
    }


    /**
     * A script's waypoints reach the locator bar of the player whose bar holds them and nobody else's.
     *
     * The probe puts a location waypoint ten blocks east and an entity waypoint on a pig on the bar,
     * moves the first two blocks east, which its selector draws as a square rather than a circle,
     * and recolours it, then the pig goes, and last the first waypoint is disabled. A second player
     * stands beside the first and is sent none of it.
     */
    @GameTest(maxTicks = 100)
    public void aScriptsWaypointsReachOnlyTheBarTheyWereAddedTo(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }

        LocatorBarViewer viewer = LocatorBarViewer.join(helper, STAND);
        LocatorBarViewer bystander = LocatorBarViewer.join(helper, STAND.east(2));
        //? if >=26.2 {
        Mob pig = helper.spawnWithNoFreeWill(net.minecraft.world.entity.EntityTypes.PIG, STAND.south(3));
        //?} else {
        /*Mob pig = helper.spawnWithNoFreeWill(EntityType.PIG, STAND.south(3));
        *///?}
        pig.setNoGravity(true);
        pig.addTag("tp_beacon");
        Vec3 stood = viewer.player().position();
        Runnable leave = () -> {
            viewer.leave();
            bystander.leave();
        };
        Consumer<String> step = name -> BedrockLines.run(helper,
            PlatformCommands.commandSourceOf(viewer.player(), helper.getLevel()), "scriptevent tp:waypoint " + name);

        step.accept("add");
        LocatorBarViewer.after(helper, DELIVERED, leave, () -> {
            expectTag(helper, viewer.player(), "tp:waypoint_again_LocatorBarError_WaypointAlreadyExists");
            expectTag(helper, viewer.player(), "tp:waypoint_add_count_2");
            viewer.expect(helper, "mcaddon:circle", BlockPos.containing(stood.add(10, 0, 0)), 0xFF0000);
            viewer.expect(helper, "mcaddon:small_star", pig.blockPosition(), null);
            helper.assertTrue(viewer.shown().size() == 2, "The bar shows " + viewer.shown() + ".");
            helper.assertTrue(bystander.shown().isEmpty(), "A player whose bar holds nothing was sent "
                + bystander.shown() + ".");
            step.accept("move");
        });
        LocatorBarViewer.after(helper, 2 * DELIVERED, leave, () -> {
            viewer.expect(helper, "mcaddon:square", BlockPos.containing(stood.add(2, 0, 0)), 0x00FF00);
            helper.assertTrue(viewer.shown().size() == 2, "Moving a waypoint left " + viewer.shown() + ".");
            pig.discard();
        });
        LocatorBarViewer.after(helper, 3 * DELIVERED, leave, () -> {
            helper.assertTrue(viewer.shown().size() == 1, "A waypoint on a pig that is gone is still shown: "
                + viewer.shown() + ".");
            step.accept("check");
        });
        LocatorBarViewer.after(helper, 4 * DELIVERED, leave, () -> {
            expectTag(helper, viewer.player(), "tp:waypoint_check_count_1");
            expectTag(helper, viewer.player(), "tp:waypoint_check_beacon_false_false");
            step.accept("hide");
        });
        LocatorBarViewer.after(helper, 5 * DELIVERED, leave, () -> {
            helper.assertTrue(viewer.shown().isEmpty(), "A disabled waypoint is still shown: " + viewer.shown() + ".");
            leave.run();
            helper.succeed();
        });
    }

    /**
     * A player with no client, joined through a connection whose far end is a queue, which keeps the
     * waypoints the server tracks on its locator bar the way a client's waypoint manager does.
     */
    record LocatorBarViewer(ServerPlayer player, EmbeddedChannel channel,
        Map<Either<UUID, String>, TrackedWaypoint> waypoints) implements TrackedWaypointManager {
        static LocatorBarViewer join(GameTestHelper helper, BlockPos at) {
            MinecraftServer server = helper.getLevel().getServer();
            GameProfile profile = new GameProfile(UUID.randomUUID(), "Viewer");
            ServerPlayer player =
                new ServerPlayer(server, helper.getLevel(), profile, ClientInformation.createDefault());
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            EmbeddedChannel channel = new EmbeddedChannel(connection);
            server.getPlayerList()
                .placeNewPlayer(connection, player, CommonListenerCookie.createInitial(profile, false));
            BlockPos spot = helper.absolutePos(at);
            PlatformMobs.placeAt(player, spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0f, 0f);
            player.setGameMode(GameType.SPECTATOR);
            LocatorBarViewer viewer = new LocatorBarViewer(player, channel, new HashMap<>());
            helper.onEachTick(viewer::drain);
            return viewer;
        }

        /** Runs a stage of a test later, taking the viewers out of the world when it fails. */
        static void after(GameTestHelper helper, int ticks, Runnable leave, Runnable stage) {
            helper.runAfterDelay(ticks, () -> {
                try {
                    stage.run();
                } catch (RuntimeException | AssertionError failed) {
                    leave.run();
                    throw failed;
                }
            });
        }

        /** The waypoints a script put on this bar, leaving out the players Java shows by itself. */
        List<String> shown() {
            return waypoints.values().stream()
                .filter(waypoint -> waypoint.icon().style.identifier().getNamespace().equals("mcaddon"))
                .map(waypoint -> waypoint.icon().style.identifier() + " at " + position(waypoint)
                    + " in " + waypoint.icon().color)
                .toList();
        }

        void expect(GameTestHelper helper, String style, BlockPos at, Integer color) {
            String wanted = style + " at " + at.toShortString() + " in " + java.util.Optional.ofNullable(color);
            helper.assertTrue(shown().contains(wanted), "The bar shows " + shown() + " rather than " + wanted + ".");
        }

        private static String position(TrackedWaypoint waypoint) {
            ByteBuf contents = Unpooled.buffer();
            waypoint.writeContents(contents);
            return new BlockPos(VarInt.read(contents), VarInt.read(contents), VarInt.read(contents)).toShortString();
        }

        void leave() {
            player.level().getServer().getPlayerList().remove(player);
        }

        private void drain() {
            Object packet;
            while ((packet = channel.readOutbound()) != null) {
                if (packet instanceof ClientboundTrackedWaypointPacket tracked) tracked.apply(this);
            }
        }

        @Override
        public void trackWaypoint(TrackedWaypoint waypoint) {
            waypoints.put(waypoint.id(), waypoint);
        }

        @Override
        public void updateWaypoint(TrackedWaypoint waypoint) {
            waypoints.put(waypoint.id(), waypoint);
        }

        @Override
        public void untrackWaypoint(TrackedWaypoint waypoint) {
            waypoints.remove(waypoint.id());
        }
    }

    private static void expectTag(GameTestHelper helper, Entity entity, String tag) {
        helper.assertTrue(Platform.tagsOf(entity).contains(tag),
            "The pack's script left " + Platform.tagsOf(entity) + " rather than " + tag + ".");
    }
}
