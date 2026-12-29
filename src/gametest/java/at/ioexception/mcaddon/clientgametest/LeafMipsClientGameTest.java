package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.BlockAtlasMips;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;

import java.util.concurrent.atomic.AtomicReference;

/**
 * While Bedbug Vibrant draws, the block atlas's mip levels take Bedrock's alpha, the plain mean of the
 * four texels above (FINDINGS-RE 113.5), so leaves seen from far off draw solid: an oak leaf's level 2
 * keeps 0.94 of its texels and level 3 all of them. Java scales each level's alpha toward the coverage
 * of level 0, so its level 2 keeps 0.69 of them, its alphas just over and under the cut.
 *
 * The player looks straight at a wall of oak leaves one block thick, far enough off that a leaf texel
 * spans {@link #TEXELS_A_PIXEL} pixels, which the atlas is read between levels 1 and 2 for, with a wall
 * of red concrete a few blocks behind it. Every red pixel in the middle of the leaves is concrete seen
 * through a hole. The pack draws the frame twice, with the atlas it builds and with Java's.
 */
public final class LeafMipsClientGameTest implements FabricClientGameTest {
    private static final int FOV = 110;
    private static final double TEXELS_A_PIXEL = 3;
    /** Half the side of the square of leaves read, in blocks; the wall reaches past it on every side. */
    private static final int READ = 6;
    private static final int LEAVES_HALF_WIDTH = 12;
    private static final int BACKDROP_HALF_WIDTH = 30;
    /** Fabric's test worlds load 5 chunks either way. */
    private static final int LEAST_RENDER_DISTANCE = 5;
    /**
     * Read between levels 1 and 2, with both faces of each leaf drawn (DoubleSidedCutout), Bedrock's alpha
     * leaves no concrete in view and Java's about 0.02: Bedrock's level 2 of an oak leaf keeps 0.938 of its
     * texels and Java's 0.688, and only a hole clear in both faces of a leaf shows the concrete.
     */
    private static final double BEDROCK_MOST = 0.005;
    private static final double JAVA_LEAST = 0.01;

    private static final int ATLAS_TICKS = 120 * 20;

    private int renderDistance = LEAST_RENDER_DISTANCE;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        // The tests hold the atlas Java's unless a test asks (BlockAtlasMips.following).
        boolean followed = context.computeOnClient(client -> BlockAtlasMips.following(true));
        try {
            try (TestSingleplayerContext world = context.worldBuilder().create()) {
                Worlds.waitForChunks(world);
                double boxed;
                double java;
                try (VibrantShaders _ = VibrantShaders.choose(context)) {
                    Stage.build(context, world, "spectator");
                    context.runOnClient(client -> PlatformRender.hideHud(client, true));
                    int eye = Stage.FLOOR + 2;
                    double perPixel = context.computeOnClient(client -> 2 * Math.tan(Math.toRadians(FOV / 2.0))
                        / client.getWindow().getHeight());
                    int distance = (int) Math.round(TEXELS_A_PIXEL / (16 * perPixel));
                    int halfSide = (int) (READ / (distance * perPixel));
                    renderDistance = Math.max(LEAST_RENDER_DISTANCE, (distance + 3) / 16 + 2);
                    look(context);
                    world.getServer().runCommand("gamerule advance_time false");
                    world.getServer().runCommand(wall(eye, distance, LEAVES_HALF_WIDTH, "oak_leaves[persistent=true]"));
                    world.getServer().runCommand(wall(eye, distance + 3, BACKDROP_HALF_WIDTH, "red_concrete"));
                    BlockPos far = new BlockPos(0, eye, distance + 3);
                    context.waitFor(client -> client.level.isLoaded(far)
                        && !client.level.getBlockState(far).isAir(), 600);
                    Worlds.waitForChunks(world);
                    context.waitTicks(40);
                    boxed = redShare(context, halfSide);
                    context.runOnClient(client -> BlockAtlasMips.following(false));
                    context.waitFor(client -> BlockAtlasMips.follows() && Worlds.overlay(client) == null, ATLAS_TICKS);
                    look(context);
                    Worlds.waitForChunks(world);
                    context.waitTicks(40);
                    java = redShare(context, halfSide);
                    context.runOnClient(client -> PlatformRender.hideHud(client, false));
                }
                System.out.println("Leaf holes with Bedrock's mip alpha " + boxed + ", with Java's " + java);

                Assert.that(java >= JAVA_LEAST,
                    () -> "with Java's mip levels " + java + " of the leaves show concrete through their holes: "
                        + "the stage does not read the leaves it means to.");
                Assert.that(boxed <= BEDROCK_MOST,
                    () -> "with Bedbug Vibrant's atlas " + boxed + " of the leaves show concrete through their holes "
                        + "(Java's mip levels " + java + "), where Bedrock's box filtered alpha keeps " + BEDROCK_MOST
                        + " or less clear.");
            }
        } finally {
            context.runOnClient(client -> BlockAtlasMips.following(followed));
        }
    }

    /** Widens the view and the render distance, which a test world puts back as it opens, and looks south. */
    private void look(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.options.fov().set(FOV);
            client.options.renderDistance().set(renderDistance);
            client.options.broadcastOptions();
        });
        Stage.lookAt(context, context.computeOnClient(client -> client.player.getEyePosition()).add(0, 0, 1));
    }

    /** A wall across the view, `halfWidth` blocks either way of the eye, `distance` blocks south. */
    private static String wall(int eye, int distance, int halfWidth, String block) {
        return "fill " + -halfWidth + " " + (eye - halfWidth) + " " + distance + " "
            + halfWidth + " " + (eye + halfWidth) + " " + distance + " " + block;
    }

    /** The share of red among the red and green pixels within `halfSide` pixels of the frame's middle. */
    private static double redShare(ClientGameTestContext context, int halfSide) {
        AtomicReference<double[]> counts = new AtomicReference<>();
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                int middleX = image.getWidth() / 2;
                int middleY = image.getHeight() / 2;
                double red = 0;
                double green = 0;
                for (int y = middleY - halfSide; y <= middleY + halfSide; y++) {
                    for (int x = middleX - halfSide; x <= middleX + halfSide; x++) {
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
        Assert.that(read[0] + read[1] > 0.8 * (2 * halfSide + 1) * (2 * halfSide + 1), () -> "of the "
            + (2 * halfSide + 1) * (2 * halfSide + 1) + " pixels read " + read[0] + " are red and " + read[1]
            + " green: the leaves and the concrete do not fill the middle of the frame.");
        return read[0] / (read[0] + read[1]);
    }
}
