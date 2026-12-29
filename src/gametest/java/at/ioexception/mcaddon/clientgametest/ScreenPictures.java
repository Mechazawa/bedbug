package at.ioexception.mcaddon.clientgametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;

/**
 * Pictures of the open screen for a person to look over, in `screen-pictures/` of the client's run
 * directory: one at the window's own GUI scale, and one at GUI scale 1, which lays the screen out
 * as a large window does.
 */
final class ScreenPictures {
    private ScreenPictures() {
    }

    static void save(ClientGameTestContext context, String name) {
        Path folder = FabricLoader.getInstance().getGameDir().resolve("screen-pictures");
        BundledAddonsClientGameTest.screenshot(context, folder.resolve(name + ".png"));
        int scale = context.computeOnClient(client -> client.options.guiScale().get());
        context.runOnClient(client -> {
            client.options.guiScale().set(1);
            client.resizeGui();
        });
        BundledAddonsClientGameTest.screenshot(context, folder.resolve(name + "-wide.png"));
        context.runOnClient(client -> {
            client.options.guiScale().set(scale);
            client.resizeGui();
        });
        context.waitTicks(2);
    }
}
