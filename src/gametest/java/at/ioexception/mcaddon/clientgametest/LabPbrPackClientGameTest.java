package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import at.ioexception.mcaddon.resource.AddonPacks;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.IntBinaryOperator;

/**
 * Bedbug Vibrant draws the game's blocks under a labPBR resource pack as the pack means them, though
 * the channels such a pack fills are the ones Bedbug marks its add-ons' sidecars in.
 *
 * The resource pack paints white and orange terracotta the same grey under the same normal map, turned
 * 70 degrees from the face, and gives orange terracotta's `_n` an ambient occlusion of a half in blue,
 * where white terracotta's holds none. Both top faces at noon show the same light. Read as Bedbug's
 * edge form mark, the occlusion would draw orange terracotta flat and far brighter.
 *
 * It also paints the poppy, a cutout plant, clear all over, with an `_s` of porosity 32 in blue, so a
 * poppy on red concrete shows the red through it. Read as Bedbug's tint mask, the porosity would draw
 * the poppy's quads opaque and black.
 */
public final class LabPbrPackClientGameTest implements FabricClientGameTest {
    private static final int GREY = 0xFF969696;
    /** A labPBR normal turned 70 degrees from the face toward the top of the image, as tp:tilt's. */
    private static final int TILTED = 0x800F;
    /** How far the two terracottas' light may differ, as a share. */
    private static final double SAME = 0.1;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        Path pack = writePack();
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            AddonPacks.lowestResources(() -> pack);
            reload(context);
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("setblock -1 " + Stage.FLOOR + " -3 minecraft:white_terracotta");
            world.getServer().runCommand("setblock 1 " + Stage.FLOOR + " -3 minecraft:orange_terracotta");
            world.getServer().runCommand("setblock 0 " + Stage.FLOOR + " -3 minecraft:red_concrete");
            world.getServer().runCommand("setblock 0 " + (Stage.FLOOR + 1) + " -3 minecraft:poppy");
            world.getServer().runCommand("tp @a 0.5 " + (Stage.FLOOR + 1) + " -1.5");
            context.waitFor(client -> client.player.getZ() == -1.5);
            context.runOnClient(client -> PlatformRender.hideHud(client, true));
            Worlds.waitForChunks(world);

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
            double plain = BlockPbrClientGameTest.faceLight(context, shaders, -1);
            double occluded = BlockPbrClientGameTest.faceLight(context, shaders, 1);
            Vector3f throughPoppy = BlockPbrClientGameTest.ungraded(context, new Vec3(0.5, Stage.FLOOR + 1.5, -2.5));
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            Assert.that(throughPoppy.x > 2 * throughPoppy.y, () -> "a clear poppy whose labPBR `_s` holds a porosity"
                + " of 32 shows " + throughPoppy + ", not the red concrete under it.");
            double share = occluded / plain;
            Assert.near(share, 1, SAME, "orange terracotta's top face, whose labPBR `_n` holds an ambient occlusion"
                + " of a half, over white terracotta's under the same normal map and none (" + occluded + " over "
                + plain + ")");
        } finally {
            AddonPacks.lowestResources(MojangDownload.MATERIALS::held);
            reload(context);
        }
    }

    private static void reload(ClientGameTestContext context) {
        context.runOnClient(client -> client.reloadResourcePacks());
        context.waitTicks(5);
        Worlds.waitForClient(context, client -> Worlds.overlay(client) == null, 600,
            () -> "the resources never finished reloading.");
    }

    private static Path writePack() {
        try {
            Path pack = Files.createTempDirectory("labpbr").resolve("pack");
            Path blocks = Files.createDirectories(pack.resolve("assets/minecraft/textures/block"));
            image(blocks.resolve("white_terracotta.png"), (x, y) -> GREY);
            image(blocks.resolve("orange_terracotta.png"), (x, y) -> GREY);
            image(blocks.resolve("white_terracotta_n.png"), (x, y) -> 0xFF000000 | TILTED << 8 | 0xFF);
            image(blocks.resolve("orange_terracotta_n.png"), (x, y) -> 0xFF000000 | TILTED << 8 | 0x80);
            image(blocks.resolve("poppy.png"), (x, y) -> 0);
            image(blocks.resolve("poppy_s.png"), (x, y) -> 0xFF000020);
            return pack;
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    private static void image(Path file, IntBinaryOperator paint) throws IOException {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) image.setRGB(x, y, paint.applyAsInt(x, y));
        }
        ImageIO.write(image, "png", file.toFile());
    }
}
