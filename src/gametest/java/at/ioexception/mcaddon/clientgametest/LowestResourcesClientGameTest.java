package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonPacks;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * The block materials are offered under every add-on and over the game's own resources, as Bedrock's
 * own pack lies under every pack. A pack stands in for them holding one image at the path of one of the
 * test add-on's own, as an add-on shipping its own `_s` for a texture would. The client's selected
 * resource packs are read in their order, lowest first, and the image is read back from the add-on.
 */
public final class LowestResourcesClientGameTest implements FabricClientGameTest {
    private static final String LOWEST = "mcaddon/bedrock_block_materials";

    @Override
    public void runTest(ClientGameTestContext context) {
        Path addOn = ActiveAddons.active().converted().stream().filter(one -> one.namespace().equals("tp"))
            .findFirst().orElseThrow(() -> new AssertionError("The test add-on is not active.")).root();
        Path pack;
        String shared;
        try (Stream<Path> walk = Files.walk(addOn.resolve("assets/tp/textures"))) {
            Path found = walk.filter(path -> path.toString().endsWith(".png")).findFirst()
                .orElseThrow(() -> new AssertionError("The test add-on holds no image."));
            shared = addOn.relativize(found).toString().replace('\\', '/');
            pack = Files.createDirectories(Files.createTempDirectory("lowest").resolve("pack"));
            Files.createDirectories(pack.resolve(shared).getParent());
            Files.write(pack.resolve(shared), new byte[] {1, 2, 3});
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
        Identifier image = Platform.id("tp", shared.substring("assets/tp/".length()));
        AddonPacks.lowestResources(() -> pack);
        try {
            context.runOnClient(client -> client.reloadResourcePacks());
            context.waitTicks(5);
            Worlds.waitForClient(context, client -> Worlds.overlay(client) == null, 600,
                () -> "the resources never finished reloading.");
            List<String> selected = context.computeOnClient(client ->
                List.copyOf(client.getResourcePackRepository().getSelectedIds()));
            int lowest = selected.indexOf(LOWEST);
            Assert.that(lowest > selected.indexOf("vanilla"),
                () -> "The block materials are not offered over the game's own resources: " + selected);
            Assert.that(selected.stream().filter(id -> id.startsWith("mcaddon/") && !id.equals(LOWEST))
                    .allMatch(id -> selected.indexOf(id) > lowest),
                () -> "An add-on lies under the block materials: " + selected);
            String from = context.computeOnClient(client -> client.getResourceManager().getResource(image)
                .map(Resource::sourcePackId).orElse("nothing"));
            Assert.that("mcaddon/tp".equals(from), () -> image + " is read from " + from + ", not from the add-on.");
        } finally {
            AddonPacks.lowestResources(MojangDownload.MATERIALS::held);
            context.runOnClient(client -> client.reloadResourcePacks());
            context.waitTicks(5);
            Worlds.waitForClient(context, client -> Worlds.overlay(client) == null, 600,
                () -> "the resources never finished reloading.");
        }
    }
}
