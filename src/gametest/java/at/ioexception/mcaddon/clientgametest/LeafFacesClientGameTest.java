package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.atomic.AtomicReference;

/**
 * While Bedbug Vibrant draws, a leaf's faces are drawn from both sides (`DoubleSidedCutout`), as Bedrock
 * draws its leaves with culling off (FINDINGS-RE 113.4), so through a hole in a leaf's near face the
 * back of its far face shows. Java culls the far face, and the hole shows what lies behind the block.
 *
 * The player looks straight at one oak leaf three blocks off, with red concrete three blocks behind it,
 * in a closed room lit by light blocks. The middle of the leaf's face is read at mip level 0, with the
 * pack and without it: red is concrete through a hole. Java shows the third of the texels the oak leaf
 * leaves clear; with both faces drawn only the texels clear in both faces let the concrete through.
 */
public final class LeafFacesClientGameTest implements FabricClientGameTest {
    private static final int LEAF_Z = 4;
    /** Half the side of the square read, as a share of the leaf face's side on the screen. */
    private static final double READ = 0.3;
    private static final double JAVA_LEAST = 0.25;
    private static final double BOTH_SIDES_MOST = 0.15;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            double both;
            try (VibrantShaders _ = VibrantShaders.choose(context)) {
                Stage.build(context, world, "spectator");
                int eye = Stage.FLOOR + 2;
                world.getServer().runCommand("fill -6 " + (eye - 4) + " 1 6 " + (eye + 4) + " " + (LEAF_Z + 4)
                    + " light[level=15]");
                world.getServer().runCommand("fill -6 " + (eye - 4) + " " + (LEAF_Z + 3) + " 6 " + (eye + 4) + " "
                    + (LEAF_Z + 3) + " red_concrete");
                world.getServer().runCommand("setblock 0 " + eye + " " + LEAF_Z + " oak_leaves[persistent=true]");
                context.runOnClient(client -> PlatformRender.hideHud(client, true));
                Worlds.waitForChunks(world);
                Stage.lookAt(context, new Vec3(0.5, eye + 0.5, LEAF_Z));
                context.waitTicks(20);
                both = redShare(context, eye);
            }
            Worlds.waitForChunks(world);
            context.waitTicks(20);
            double culled = redShare(context, Stage.FLOOR + 2);
            context.runOnClient(client -> PlatformRender.hideHud(client, false));
            System.out.println("Leaf holes with Bedbug Vibrant " + both + ", without it " + culled);

            Assert.that(culled >= JAVA_LEAST, () -> "Java shows " + culled + " of a leaf as concrete through its "
                + "holes, where an oak leaf leaves a third of its texels clear: the stage does not read the leaf.");
            Assert.that(both <= BOTH_SIDES_MOST, () -> "with Bedbug Vibrant " + both + " of a leaf shows concrete "
                + "through its holes (Java " + culled + "), where the far face drawn from behind fills most of them.");
        }
    }

    /** The share of red among the red and green pixels in the middle of the leaf's near face. */
    private static double redShare(ClientGameTestContext context, int eye) {
        AtomicReference<double[]> counts = new AtomicReference<>();
        double fov = context.computeOnClient(client -> (double) client.options.fov().get());
        double distance = context.computeOnClient(client -> LEAF_Z - client.player.getEyePosition().z);
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                double side = image.getHeight() / (2 * Math.tan(Math.toRadians(fov / 2)) * distance);
                int half = (int) (READ * side);
                double red = 0;
                double green = 0;
                for (int y = image.getHeight() / 2 - half; y <= image.getHeight() / 2 + half; y++) {
                    for (int x = image.getWidth() / 2 - half; x <= image.getWidth() / 2 + half; x++) {
                        int pixel = image.getPixel(x, y);
                        int r = pixel >> 16 & 0xFF;
                        int g = pixel >> 8 & 0xFF;
                        if (r > 2 * g && r > 30) red++;
                        if (g > 1.2 * r && g > 30) green++;
                    }
                }
                counts.set(new double[] {red, green});
            }
        }));
        context.waitFor(client -> counts.get() != null);
        double[] read = counts.get();
        Assert.that(read[0] + read[1] > 1000, () -> "the middle of the leaf shows " + read[0] + " red and "
            + read[1] + " green pixels, too few to tell the leaf by.");
        return read[0] / (read[0] + read[1]);
    }
}
