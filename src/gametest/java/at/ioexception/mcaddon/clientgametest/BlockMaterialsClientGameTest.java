package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.platform.PlatformRender;
import at.ioexception.mcaddon.resource.BlockMaterials;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bedbug Vibrant lights the game's own blocks with Bedrock's block materials once they are held.
 *
 * The build copies Mojang's block texture sets out of a local `bedrock-samples` checkout into the
 * client's cache (`stageMojangFiles`), so nothing is downloaded; without the checkout or Iris the test
 * asserts nothing and says so. A row of copper, gold, glowstone and stone stands in noon light. The
 * copper block, a whole metal in Bedrock's material, is drawn otherwise with the materials than
 * without them, and glowstone, which Bedrock's material makes glow, keeps colour in its brightest
 * channel. Each frame is saved as `block-materials-<on|off>.png` in the run directory to look at.
 */
public final class BlockMaterialsClientGameTest implements FabricClientGameTest {
    private static final String LOWEST = "mcaddon/bedrock_block_materials";
    private static final int PATIENCE = 1200;
    /** How far the copper's pixel has to move, in eight bit steps of its brightest channel. */
    private static final int MOVED = 6;

    @Override
    public void runTest(ClientGameTestContext context) {
        BlockMaterials listed = BlockMaterials.listed();
        Path folder = listed.folder(McAddonPaths.cache());
        if (!listed.missing(folder).isEmpty() || !VibrantShaders.available()) {
            McAddon.LOGGER.warn("BlockMaterialsClientGameTest asserts nothing: {} of Mojang's block materials are not"
                + " staged in {}, or Iris is not installed.", listed.missing(folder).size(), folder);
            return;
        }

        context.runOnClient(client -> MojangDownload.MATERIALS.agree());
        Worlds.waitForClient(context, client -> PlatformClient.overlay(client) == null
                && client.getResourcePackRepository().getSelectedIds().contains(LOWEST), PATIENCE,
            () -> "the block materials never entered the resources: " + MojangDownload.MATERIALS.progress());
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            String[] blocks = {"copper_block", "gold_block", "glowstone", "stone"};
            for (int index = 0; index < blocks.length; index++) {
                world.getServer().runCommand("setblock " + (index * 2 - 3) + " " + (Stage.FLOOR + 1) + " 3 minecraft:"
                    + blocks[index]);
            }
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.PBR, true);
            });
            Worlds.waitForChunks(world);
            Vec3 copper = new Vec3(-2.5, Stage.FLOOR + 1.5, 2.95);
            Vec3 glowstone = new Vec3(1.5, Stage.FLOOR + 1.5, 2.95);

            int copperOn = shaders.pixelAt(copper);
            int glowstoneOn = shaders.pixelAt(glowstone);
            Stage.lookAt(context, new Vec3(0, Stage.FLOOR + 1.5, 3));
            save(context, "on");

            context.runOnClient(client -> {
                MojangDownload.MATERIALS.decline();
                client.reloadResourcePacks();
            });
            Worlds.waitForClient(context, client -> PlatformClient.overlay(client) == null
                    && !client.getResourcePackRepository().getSelectedIds().contains(LOWEST), PATIENCE,
                () -> "the block materials stayed in the resources once declined.");
            int copperOff = shaders.pixelAt(copper);
            Stage.lookAt(context, new Vec3(0, Stage.FLOOR + 1.5, 3));
            save(context, "off");
            world.getServer().runCommand("gamerule advance_time true");
            context.runOnClient(client -> PlatformRender.hideHud(client, false));

            int moved = java.util.stream.IntStream.of(0, 8, 16)
                .map(shift -> Math.abs((copperOn >> shift & 0xFF) - (copperOff >> shift & 0xFF))).max().orElse(0);
            Assert.that(moved >= MOVED, () -> "copper looks the same with Bedrock's block materials ("
                + Integer.toHexString(copperOn & 0xFFFFFF) + ") as without ("
                + Integer.toHexString(copperOff & 0xFFFFFF) + ").");
            Assert.that(java.util.stream.IntStream.of(0, 8, 16).anyMatch(shift -> (glowstoneOn >> shift & 0xFF) < 250),
                () -> "glowstone is blown out to white: " + Integer.toHexString(glowstoneOn & 0xFFFFFF));
        } finally {
            context.runOnClient(client -> MojangDownload.MATERIALS.decline());
        }
    }

    private static void save(ClientGameTestContext context, String label) {
        context.waitTicks(20);
        Path file = FabricLoader.getInstance().getGameDir().resolve("block-materials-" + label + ".png");
        AtomicBoolean written = new AtomicBoolean();
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                image.writeToFile(file);
            } catch (IOException failed) {
                throw new UncheckedIOException(failed);
            }
            written.set(true);
        }));
        context.waitFor(client -> written.get());
        Assert.that(Files.exists(file), "the frame was not saved to " + file);
    }
}
