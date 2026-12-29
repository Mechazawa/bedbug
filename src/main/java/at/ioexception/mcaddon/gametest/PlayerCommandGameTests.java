package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.server.CommandReport;
import at.ioexception.mcaddon.server.PackCommand;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * What `/bedrock` lets a player run at each permission level: a player with no operator entry runs
 * the commands Bedrock allows everybody and is refused the rest, and an operator runs both.
 */
public final class PlayerCommandGameTests {
    private static final BlockPos STAND = new BlockPos(3, 2, 3);

    @GameTest()
    public void aPlayerWithNoOperatorLevelRunsListAndTell(GameTestHelper helper) {
        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        try {
            List<String> listed = typed(helper, listener.player(), "bedrock list");
            helper.assertTrue(listed.stream().anyMatch(line -> line.contains("players online")),
                "/bedrock list said " + listed);
            List<String> told = typed(helper, listener.player(), "bedrock tell Listener greetings");
            helper.assertTrue(told.stream().noneMatch(line -> line.contains("Unknown")),
                "/bedrock tell said " + told);
        } finally {
            listener.leave();
        }
        helper.succeed();
    }

    @GameTest()
    public void aPlayerWithNoOperatorLevelIsRefusedTheRest(GameTestHelper helper) {
        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        try {
            ServerPlayer player = listener.player();
            typed(helper, player, "bedrock give @s minecraft:stone");
            helper.assertTrue(player.getInventory().isEmpty(), "a player with no level was given an item.");

            typed(helper, player, "bedrock summon minecraft:pig ~ ~ ~");
            helper.assertTrue(near(helper, player).isEmpty(),
                "a player with no level summoned " + near(helper, player));

            List<String> packs = typed(helper, player, "mcaddon packs full");
            helper.assertTrue(packs.stream().anyMatch(line -> line.contains("Unknown")),
                "a player with no level ran mcaddon: " + packs);

            List<String> events = typed(helper, player, "bedrock scriptevent tp:nothing x");
            helper.assertTrue(events.stream().anyMatch(line -> line.contains("Unknown")),
                "a player with no level ran a script event: " + events);
        } finally {
            listener.leave();
        }
        helper.succeed();
    }

    @GameTest()
    public void anOperatorRunsGiveSummonAndPacks(GameTestHelper helper) {
        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        ServerPlayer player = listener.player();
        MinecraftServer server = helper.getLevel().getServer();
        //? if >=26 {
        server.getPlayerList().op(player.nameAndId(),
            java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER),
            java.util.Optional.empty());
        //?} else {
        /*PlatformCommands.setOperator(server, player, true);
        *///?}
        try {
            List<String> given = typed(helper, player, "bedrock give @s minecraft:stone");
            helper.assertFalse(player.getInventory().isEmpty(), "an operator was given no item: " + given);

            typed(helper, player, "bedrock summon minecraft:pig ~ ~ ~");
            helper.assertFalse(near(helper, player).isEmpty(), "an operator summoned nothing.");

            List<String> packs = typed(helper, player, "mcaddon packs full");
            helper.assertTrue(!packs.isEmpty() && packs.stream().noneMatch(line -> line.contains("Unknown")),
                "an operator was told " + packs);
        } finally {
            PlatformCommands.setOperator(server, player, false);
            near(helper, player).forEach(Entity::discard);
            listener.leave();
        }
        helper.succeed();
    }

    @GameTest()
    public void aPacksCommandRunsAtFunctionLevelWhateverThePlayersOwnLevel(GameTestHelper helper) {
        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        ServerPlayer player = listener.player();
        MinecraftServer server = helper.getLevel().getServer();
        int limit = server.getPlayerList().getMaxPlayers();
        try {
            PackCommand.tryFrom(null, "tag @s add tp_authority")
                .run(player.createCommandSourceStack(), CommandReport.NONE);
            helper.assertTrue(Platform.tagsOf(player).contains("tp_authority"),
                "a pack's tag command did not run as a player with no operator level.");

            //? if >=26 {
            server.getPlayerList().op(player.nameAndId(),
                java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER),
                java.util.Optional.empty());
            //?} else {
            /*PlatformCommands.setOperator(server, player, true);
            *///?}
            PackCommand.tryFrom(null, "setmaxplayers " + (limit + 7))
                .run(player.createCommandSourceStack(), CommandReport.NONE);
            helper.assertTrue(server.getPlayerList().getMaxPlayers() == limit,
                "a pack's setmaxplayers ran with an operator's own authority.");
        } finally {
            PlatformCommands.setOperator(server, player, false);
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                "bedrock setmaxplayers " + limit);
            listener.leave();
        }
        helper.succeed();
    }

    private static List<Entity> near(GameTestHelper helper, ServerPlayer player) {
        AABB box = player.getBoundingBox().inflate(3);
        return helper.getLevel().getEntities((Entity) null, box,
            entity -> !(entity instanceof Player) && entity.getType() != null
                && entity.getType().toString().contains("pig"));
    }

    /** Types the line as the player would and returns what the server said back. */
    private static List<String> typed(GameTestHelper helper, ServerPlayer player, String line) {
        List<String> heard = new ArrayList<>();
        CommandSource capture = new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                heard.add(message.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        MinecraftServer server = helper.getLevel().getServer();
        server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withSource(capture), line);
        return heard;
    }
}
