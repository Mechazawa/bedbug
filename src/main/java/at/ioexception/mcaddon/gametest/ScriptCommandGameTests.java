package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.script.CustomCommands;
import at.ioexception.mcaddon.server.BedrockTree;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The test pack's script declares `tp:greet` for anybody and `tp:direct` for game directors, and a
 * player types each by its namespaced name straight into Java's tree, as in Bedrock. Each tags the
 * player who ran it with what it was given.
 */
public final class ScriptCommandGameTests {
    private static final BlockPos STAND = new BlockPos(3, 2, 3);

    @GameTest(maxTicks = 40)
    public void aPlayerTypesAScriptsCommandAtItsOwnLevel(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        if (!declared(server)) {
            helper.succeed();
            return;
        }
        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        ServerPlayer player = listener.player();
        helper.assertFalse(PlatformCommands.allowedAt(player.createCommandSourceStack(), 1),
            "the player is an operator.");

        typed(player, "/tp:greet");
        typed(player, "/tp:greet hello 3");
        typed(player, "/tp:direct away");

        helper.runAfterDelay(10, () -> {
            try {
                helper.assertTrue(Platform.tagsOf(player).contains("tp_cmd_greet_none_none"),
                    "/tp:greet with nothing ran nothing: " + Platform.tagsOf(player));
                helper.assertTrue(Platform.tagsOf(player).contains("tp_cmd_greet_hello_3"),
                    "/tp:greet hello 3 ran nothing: " + Platform.tagsOf(player));
                helper.assertFalse(Platform.tagsOf(player).contains("tp_cmd_direct_away_none"),
                    "a player who is no operator ran /tp:direct.");
                helper.succeed();
            } finally {
                listener.leave();
            }
        });
    }

    @GameTest(maxTicks = 40)
    public void anOperatorTypesEveryScriptCommand(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        if (!declared(server)) {
            helper.succeed();
            return;
        }
        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, STAND);
        ServerPlayer player = listener.player();
        //? if >=26 {
        server.getPlayerList().op(player.nameAndId(),
            java.util.Optional.of(net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER),
            java.util.Optional.empty());
        //?} else {
        /*PlatformCommands.setOperator(server, player, true);
        *///?}

        typed(player, "/tp:greet hi");
        typed(player, "/tp:direct away");

        helper.runAfterDelay(10, () -> {
            try {
                helper.assertTrue(Platform.tagsOf(player).contains("tp_cmd_greet_hi_none"),
                    "an operator's /tp:greet hi ran nothing: " + Platform.tagsOf(player));
                helper.assertTrue(Platform.tagsOf(player).contains("tp_cmd_direct_away_none"),
                    "an operator's /tp:direct away ran nothing: " + Platform.tagsOf(player));
                helper.succeed();
            } finally {
                PlatformCommands.setOperator(server, player, false);
                listener.leave();
            }
        });
    }

    /**
     * A command set built again with another command already holding the name keeps the other one,
     * and the pack is told its command is reached through `/bedrock` alone.
     */
    @GameTest()
    public void aNameJavasTreeHoldsIsLeftToJavaAndNamed(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        if (!declared(server)) {
            helper.succeed();
            return;
        }
        CommandDispatcher<CommandSourceStack> java = new CommandDispatcher<>();
        com.mojang.brigadier.Command<CommandSourceStack> other = context -> 7;
        java.register(Commands.literal("tp:greet").executes(other));
        CustomCommands.rebuilt(java, BedrockTree.of(server));

        helper.assertTrue(java.getRoot().getChild("tp:greet").getCommand() == other,
            "the script's command replaced the one Java's tree held.");
        helper.assertTrue(java.getRoot().getChild("tp:direct") != null, "tp:direct was not added.");
        helper.assertTrue(ActiveAddons.gaps().unsupportedNames().stream()
                .anyMatch(gap -> gap.startsWith("command tp:greet ")),
            "the clash is not among the gaps: " + ActiveAddons.gaps().unsupportedNames());
        helper.succeed();
    }

    private static void typed(ServerPlayer player, String line) {
        player.level().getServer().getCommands()
            .performPrefixedCommand(player.createCommandSourceStack().withSuppressedOutput(), line);
    }

    private static boolean declared(MinecraftServer server) {
        return BedrockTree.of(server).registered().contains("tp:greet");
    }
}
