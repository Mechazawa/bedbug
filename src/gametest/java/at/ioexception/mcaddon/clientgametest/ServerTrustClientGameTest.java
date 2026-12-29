package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.TrustedServers;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.server.ServerIdentity;
import at.ioexception.mcaddon.server.ServerSession;
import at.ioexception.mcaddon.util.Json;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

/**
 * A client keeps the identity a server presents and asks the player before it plays on a server at
 * the same address presenting another, and a server presents only a saved key.
 *
 * Three servers start in turn on one port. The first has no saved key, so it presents nothing and
 * the client keeps nothing; it then saves its key. The second starts with that saved key, which the
 * client keeps as it meets it, and deletes it. The third makes a key of its own and presents nothing
 * until it saves it; joined again it presents the new key, the client asks, and accepting puts the
 * player in the world and keeps the new key.
 */
public final class ServerTrustClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 200;
    /** Long enough for an identity sent on joining to have reached the client. */
    private static final int SETTLE = 40;

    @Override
    public void runTest(ClientGameTestContext context) {
        deleteSavedKey();
        int port = Worlds.freePort();
        String first;
        try (TestDedicatedServerContext server = Worlds.server(context, port)) {
            first = server.computeOnServer(minecraft -> ServerSession.of(minecraft).identity().publicText());
            try (var connection = server.connect()) {
                Worlds.waitForChunks(connection);
                context.waitTicks(SETTLE);
                Assert.that(context.computeOnClient(client -> trusted(address(client))) == null,
                    "The client kept the identity of a server whose key is made for one session.");
                Assert.that(context.computeOnClient(client -> !asking(PlatformClient.currentScreen())),
                    "The client asked about a server that presented no identity.");
            }
            server.runCommand("bedrock serveridentity save");
        }

        try (TestDedicatedServerContext server = Worlds.server(context, port)) {
            String kept = server.computeOnServer(minecraft -> ServerSession.of(minecraft).identity().publicText());
            Assert.that(first.equals(kept), "The second server did not start with the saved key.");
            try (var connection = server.connect()) {
                Worlds.waitForChunks(connection);
                Worlds.waitForClient(context, client -> first.equals(trusted(address(client))), PATIENCE,
                    () -> "The client did not keep the saved identity of a server it met for the first time.");
                Assert.that(context.computeOnClient(client -> !asking(PlatformClient.currentScreen())),
                    "The client asked about a server it had never met.");
            }
            server.runCommand("bedrock serveridentity delete");
        }

        try (TestDedicatedServerContext server = Worlds.server(context, port)) {
            String second = server.computeOnServer(minecraft -> ServerSession.of(minecraft).identity().publicText());
            Assert.that(!second.equals(first), "The third server started with the deleted key.");
            try (var connection = server.connect()) {
                Worlds.waitForChunks(connection);
                context.waitTicks(SETTLE);
                Assert.that(context.computeOnClient(client -> !asking(PlatformClient.currentScreen())),
                    "The client asked about a server that presented no identity.");
            }
            server.runCommand("bedrock serveridentity save");
            try (var _ = server.connect()) {
                Worlds.waitForClient(context, client -> asking(PlatformClient.currentScreen()), PATIENCE,
                    () -> "The client did not ask about a known server presenting a new identity; the screen is "
                        + PlatformClient.currentScreen() + ".");
                String address = context.computeOnClient(ServerTrustClientGameTest::address);
                Assert.that(first.equals(trusted(address)),
                    "The client trusted the new identity before it was accepted.");

                context.clickScreenButton(TrustedServers.ACCEPT);
                Worlds.waitForClient(context, client -> PlatformClient.currentScreen() == null && client.player != null,
                    PATIENCE, () -> "Accepting the new identity did not leave the player in the world.");
                Assert.that(second.equals(trusted(address)), "Accepting did not keep the new identity.");
                Assert.that(server.computeOnServer(minecraft -> minecraft.getPlayerCount()) == 1,
                    "The server does not hold the player after the new identity was accepted.");
            }
        } finally {
            deleteSavedKey();
        }
    }

    private static void deleteSavedKey() {
        try {
            Files.deleteIfExists(ServerIdentity.savedKey());
        } catch (IOException undeleted) {
            throw new UncheckedIOException(undeleted);
        }
    }

    private static boolean asking(Screen screen) {
        return screen instanceof ConfirmScreen
            && screen.getTitle().getString().equals(Component.translatable(TrustedServers.TITLE).getString());
    }

    private static String address(net.minecraft.client.Minecraft client) {
        return client.getCurrentServer() == null ? null : client.getCurrentServer().ip;
    }

    private static String trusted(String address) {
        if (address == null || !Files.isRegularFile(TrustedServers.file())) return null;
        try {
            return Json.text(Json.parseObject(TrustedServers.file()), address, null);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }
}
