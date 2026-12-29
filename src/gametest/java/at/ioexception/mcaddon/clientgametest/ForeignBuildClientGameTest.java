package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.sync.ServedArchives;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * A client refuses a server whose build of this mod reads an add-on into other blocks, items or
 * mobs than its own does, before it registers or activates anything.
 *
 * Both ends run in one process, so the server is made to describe its archives as another build
 * would (`ServedDigestMixin`) while `active` holds.
 */
public final class ForeignBuildClientGameTest implements FabricClientGameTest {
    public static volatile boolean active;

    @Override
    public void runTest(ClientGameTestContext context) {
        Served.waitForInstalled(context);
        try (TestDedicatedServerContext server = Worlds.server(context)) {
            prepare(server, true);
            Worlds.startConnecting(context, server);
            context.waitForScreen(DisconnectedScreen.class);
            String shown = context.computeOnClient(client -> Worlds.screen(client).getNarrationMessage().getString());
            Assert.that(shown.contains("This server needs Bedbug ") && shown.contains(" for "),
                "The refusal does not name the add-on built otherwise. The screen says: " + shown);
            Assert.that(context.computeOnClient(client -> client.level == null),
                "The client entered the world of a server that builds an add-on otherwise.");
            prepare(server, false);
        }
        Served.waitForInstalled(context);
        Assert.that(ActiveAddons.active() == ActiveAddons.installed(), "The refusal left another add-on set active.");
        context.setScreen(() -> new TitleScreen());
    }

    /** Has the server prepare its manifest again, as another build or as itself. */
    private static void prepare(TestDedicatedServerContext server, boolean foreign) {
        server.runOnServer(minecraft -> {
            active = foreign;
            try {
                ServedArchives.forget();
                ServedArchives.manifest();
            } finally {
                active = false;
            }
        });
    }
}
