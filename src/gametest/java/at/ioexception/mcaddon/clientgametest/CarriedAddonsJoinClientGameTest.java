package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.AddonSession;
import at.ioexception.mcaddon.client.WorldAddons;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.state.WorldAddonList;
import at.ioexception.mcaddon.sync.AddonManifest;
import at.ioexception.mcaddon.sync.ServedArchives;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A server whose world plays none of its add-ons hands every one of them out as not active, as a
 * release server does with the Showcase and the Vibrant Visuals Tour that Bedbug carries. A client
 * that registered all of them already, and plays none of them, joins and leaves such a server
 * without activating anything or reloading its resources.
 *
 * The server and the client share one process, so the server's world list makes the shared active
 * set empty as the server starts, which is what a client with no add-ons of its own plays.
 */
public final class CarriedAddonsJoinClientGameTest implements FabricClientGameTest {
    private static final String NONE = "addons-none";
    private static final AtomicInteger ACTIVATIONS = new AtomicInteger();
    private static boolean counting;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!counting) {
            ActiveAddons.onActivate(set -> ACTIVATIONS.incrementAndGet());
            counting = true;
        }
        Served.waitForInstalled(context);
        WorldAddonList list = WorldAddonList.defaults(ActiveAddons.installed());
        for (var pack : ActiveAddons.installed().packs().packs()) list = list.with(pack.manifest().uuid(), false);
        WorldAddons.pending(list);
        createEmpty();

        try (TestDedicatedServerContext server = Served.server(context, NONE, new Properties())) {
            List<AddonManifest.Entry> entries = server.computeOnServer(minecraft -> ServedArchives.manifest())
                .entries();
            Assert.that(!entries.isEmpty() && entries.stream().noneMatch(AddonManifest.Entry::active),
                "The server should hand out every add-on as not active, and hands out " + entries + ".");
            ConnectStatuses.clear();
            int before = ACTIVATIONS.get();
            try (var connection = server.connect()) {
                Worlds.waitForChunks(connection);
                Assert.that(ACTIVATIONS.get() == before && !ConnectStatuses.inOrder(List.of("mcaddon.join.converting"))
                        && !ConnectStatuses.inOrder(List.of("mcaddon.join.loading")),
                    "Joining a server whose add-ons the client registered and plays none of activated "
                        + (ACTIVATIONS.get() - before) + " sets and showed " + ConnectStatuses.shown() + ".");
            }
            context.waitTicks(40);
            Assert.that(ACTIVATIONS.get() == before,
                "Leaving that server activated " + (ACTIVATIONS.get() - before) + " sets.");
        }
        context.runOnClient(client -> AddonSession.play(ActiveAddons.home()));
        Served.waitForInstalled(context);
    }

    /** The directory a server hands out nothing from beside its own add-ons. */
    private static void createEmpty() {
        Path directory = Path.of(System.getProperty("mcaddon.served")).resolveSibling(NONE);
        try {
            Files.createDirectories(directory);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
