package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.hud.HudElement;
import at.ioexception.mcaddon.bedrock.input.InputPermission;
import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.registry.AddonFogs;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * A connection the server closes leaves the client ready for the next one.
 *
 * The client notices such a close on the network thread, and every task queued for its own thread
 * from there can be dropped as it takes the connection down. A leave of the server's add-ons queued
 * that way starts a resource reload whose stages are dropped with the rest, which leaves the reload
 * unfinished for good; the server closes the connection of a client in its world several times,
 * because that happens on some closes and not on others. The task clearing what the server set for
 * its player, here a hidden hotbar, a jump taken away and a pushed fog, can be dropped the same way,
 * so the client is left holding them as that task would have found them, and the next connection
 * has to start without them.
 */
public final class ConnectionStateClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 200;
    private static final int CLOSES = 3;
    private static final String FOG = "tp:dusk";

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestDedicatedServerContext server = Worlds.server(context)) {
            ClientSession closed = null;
            for (int close = 0; close < CLOSES; close++) {
                Worlds.waitForChunks(server.connect());
                server.runCommand("bedrock hud @a hide hotbar");
                server.runCommand("bedrock inputpermission set @a jump disabled");
                server.runCommand("bedrock fog @a push " + FOG + " test");
                Worlds.waitForClient(context, client -> ClientSession.current().hud.hides(HudElement.HOTBAR)
                        && !ClientSession.current().input.allows(InputPermission.JUMP) && PlayerFog.active() != null,
                    PATIENCE,
                    () -> "Expected the hotbar hidden, the jump taken away and a fog pushed on the client.");
                closed = context.computeOnClient(client -> ClientSession.current());

                server.runOnServer(minecraft -> List.copyOf(minecraft.getConnection().getConnections())
                    .forEach(connection -> connection.disconnect(Component.literal("Closed by the test."))));
                context.waitForScreen(DisconnectedScreen.class);
                Served.waitForInstalled(context);
            }

            ClientSession last = closed;
            context.runOnClient(client -> {
                last.hud.accept(HudElement.bits(List.of(HudElement.HOTBAR)));
                last.input.accept(InputPermission.bits(List.of(InputPermission.JUMP)));
                PlayerFog.accept(AddonFogs.definitionOf(FOG));
            });
            try (var connection = server.connect()) {
                Worlds.waitForChunks(connection);
                Assert.that(context.computeOnClient(
                        client -> !ClientSession.current().hud.hides(HudElement.HOTBAR)),
                    "The hotbar hidden for the closed connection is still hidden on the next one.");
                Assert.that(context.computeOnClient(
                        client -> ClientSession.current().input.allows(InputPermission.JUMP)),
                    "The jump taken away on the closed connection is still taken away on the next one.");
                Assert.that(context.computeOnClient(client -> PlayerFog.active() == null),
                    "The fog pushed on the closed connection is still drawn on the next one.");
            }
        }
        context.setScreen(() -> new TitleScreen());
    }
}
