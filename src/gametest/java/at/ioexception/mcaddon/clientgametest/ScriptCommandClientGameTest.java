package at.ioexception.mcaddon.clientgametest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestion;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.minecraft.client.Minecraft;

import java.util.List;

/**
 * A player on a dedicated server types the test pack's script commands by their namespaced names.
 * The client is sent `tp:greet`, which anybody may run, and suggests it; it is sent `tp:direct`,
 * which needs a game director, only once the player is made an operator.
 */
public final class ScriptCommandClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 200;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestDedicatedServerContext server = Worlds.server(context);
            var connection = server.connect()) {
            Worlds.waitForChunks(connection);
            String name = context.computeOnClient(client -> client.player.getName().getString());

            Worlds.waitForClient(context, client -> sent(client, "tp:greet"), PATIENCE,
                () -> "The client was never sent /tp:greet.");
            Assert.that(!context.computeOnClient(client -> sent(client, "tp:direct")),
                "A player who is no operator was sent /tp:direct.");
            List<String> suggested = context.computeOnClient(client -> suggested(client, "tp:gr"));
            Assert.that(suggested.contains("tp:greet"), "Typing /tp:gr suggests " + suggested);

            context.runOnClient(client -> client.player.connection.sendCommand("tp:greet typed 2"));
            Worlds.waitForServer(context, server, minecraft -> tagged(minecraft, name, "tp_cmd_greet_typed_2"),
                PATIENCE, "/tp:greet typed 2 in chat ran nothing.");

            Worlds.said(server, "op " + name);
            Worlds.waitForClient(context, client -> sent(client, "tp:direct"), PATIENCE,
                () -> "An operator was never sent /tp:direct.");
            context.runOnClient(client -> client.player.connection.sendCommand("tp:direct typed"));
            Worlds.waitForServer(context, server, minecraft -> tagged(minecraft, name, "tp_cmd_direct_typed_none"),
                PATIENCE, "An operator's /tp:direct typed in chat ran nothing.");
            Worlds.said(server, "deop " + name);
        }
    }

    private static boolean tagged(net.minecraft.server.MinecraftServer server, String name, String tag) {
        var player = server.getPlayerList().getPlayerByName(name);
        return player != null && at.ioexception.mcaddon.platform.Platform.tagsOf(player).contains(tag);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static CommandDispatcher tree(Minecraft client) {
        //? if >=26.4 {
        /*return ((at.ioexception.mcaddon.mixin.CommandBoxAccessor) client.player.connection.commandSuggestions())
            .mcaddon$dispatcher();
        *///?} else {
        return client.player.connection.getCommands();
        //?}
    }

    private static boolean sent(Minecraft client, String command) {
        return tree(client).getRoot().getChild(command) != null;
    }

    @SuppressWarnings("unchecked")
    private static List<String> suggested(Minecraft client, String typed) {
        CommandDispatcher<Object> tree = tree(client);
        return tree.getCompletionSuggestions(tree.parse(typed, client.player.connection.getSuggestionsProvider()))
            .join().getList().stream().map(Suggestion::getText).toList();
    }
}
