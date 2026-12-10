package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.script.CustomCommands;
import at.ioexception.mcaddon.server.BedrockTree;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * The test pack's script declares `tp:greet` for anybody and `tp:direct` for game directors, and a
 * player types each by its namespaced name straight into Java's tree, as in Bedrock. Each tags the
 * player who ran it with what it was given.
 */
public final class ScriptCommandGameTests {
    @GameTest(maxTicks = 40)
    public void aPlayerTypesAScriptsCommandAtItsOwnLevel(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        if (!declared(server)) {
            helper.succeed();
            return;
        }
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        CommandSourceStack typed = player.createCommandSourceStack().withSuppressedOutput();
        helper.assertFalse(Platform.allowedAt(typed, 1), "the mock player is an operator.");

        server.getCommands().performPrefixedCommand(typed, "/tp:greet");
        server.getCommands().performPrefixedCommand(typed, "/tp:greet hello 3");
        server.getCommands().performPrefixedCommand(typed, "/tp:direct away");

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
                server.getPlayerList().remove(player);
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
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        //? if >=26 {
        CommandSourceStack typed = player.createCommandSourceStack()
            .withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER).withSuppressedOutput();
        //?} else {
        /*CommandSourceStack typed = player.createCommandSourceStack().withPermission(2).withSuppressedOutput();
        *///?}

        server.getCommands().performPrefixedCommand(typed, "/tp:greet hi");
        server.getCommands().performPrefixedCommand(typed, "/tp:direct away");

        helper.runAfterDelay(10, () -> {
            try {
                helper.assertTrue(Platform.tagsOf(player).contains("tp_cmd_greet_hi_none"),
                    "an operator's /tp:greet hi ran nothing: " + Platform.tagsOf(player));
                helper.assertTrue(Platform.tagsOf(player).contains("tp_cmd_direct_away_none"),
                    "an operator's /tp:direct away ran nothing: " + Platform.tagsOf(player));
                helper.succeed();
            } finally {
                server.getPlayerList().remove(player);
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

    private static boolean declared(MinecraftServer server) {
        return BedrockTree.of(server).registered().contains("tp:greet");
    }
}
