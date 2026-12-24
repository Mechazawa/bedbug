package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.integration.IrisIntegration;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;

/**
 * An add-on registered after the client started is named to Bedbug Vibrant as an add-on block, whose
 * sidecars carry Bedbug's marks. Iris reads `block.properties` only as it loads the pack, and the pack
 * is loaded while no world is open, so the join from the title screen that registers the served
 * add-on has to have Iris load it again. The served add-on's `sv:crate` then draws under
 * `ADDON_BLOCK` in the world the join opens.
 *
 * It registers the served add-on itself only when no test before it in the same client joined a
 * dedicated server; otherwise it holds the same for a list that did not grow.
 */
public final class AddonMarkReloadClientGameTest implements FabricClientGameTest {
    private static final int ADDON_BLOCK = 10200;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        Optional<String> previousPack = context.computeOnClient(client -> IrisIntegration.chosenPack());
        boolean previouslyEnabled = context.computeOnClient(client -> IrisIntegration.shadersEnabled());
        context.runOnClient(client -> IrisIntegration.choose(Optional.of(VibrantPack.NAME), true));
        try (TestDedicatedServerContext server = Worlds.server(context);
             var connection = server.connect()) {
            Worlds.waitForChunks(connection);
            Worlds.waitForClient(context, client -> client.level != null && Iris.getCurrentPackName() != null
                && WorldRenderingSettings.INSTANCE.getBlockStateIds() != null, Served.PATIENCE,
                () -> "Iris never drew the joined world with " + VibrantPack.NAME + ".");
            int drawnAs = context.computeOnClient(client -> {
                BlockState crate = BuiltInRegistries.BLOCK.getValue(Platform.id("sv", "crate")).defaultBlockState();
                return WorldRenderingSettings.INSTANCE.getBlockStateIds().getInt(crate);
            });
            Assert.that(drawnAs == ADDON_BLOCK, () -> "sv:crate, which the join registered, draws under the id "
                + drawnAs + " where Bedbug Vibrant names every add-on block " + ADDON_BLOCK + ".");
        } finally {
            context.runOnClient(client -> IrisIntegration.choose(previousPack, previouslyEnabled));
        }
    }
}
