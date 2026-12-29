package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * While Bedbug Vibrant draws, a leaf's colour takes the shade of its face and its occlusion to the power
 * 0.8, as Bedrock's mesher writes a leaf's vertex colour, where an opaque block keeps them whole
 * (FINDINGS-RE 87.7): an unoccluded down face of leaves is 0.5^0.8, 0.574 of its tint, against 0.5.
 *
 * The player looks straight up at a ceiling half of oak leaves and half of stone, in a closed stone room
 * filled with light blocks, so every face takes the same block light and no sky. With every Vibrant
 * Visuals part off the pack draws Java's own colour with its own shade, so each pixel is read with
 * Bedbug Vibrant and again with no shader pack, and a leaf pixel has to come out 0.5^-0.2, 1.149 times
 * as bright with the pack, against the stone's ratio over the same two frames. A block of stone hangs
 * under the stone half, so the ceiling round it is occluded: the pack folds the occlusion a terrain vertex
 * brings apart from its colour (Iris's separateAo) back in, so no stone pixel comes out brighter than Java's.
 */
public final class LeafShadeClientGameTest implements FabricClientGameTest {
    private static final int HALF_WIDTH = 8;
    private static final int CEILING = Stage.FLOOR + 6;
    /** What Bedrock's leaf rule gives an unoccluded down face over the opaque rule: 0.5^0.8 / 0.5. */
    private static final double LEAF_LIFT = Math.pow(0.5, -0.2);
    private static final double TOLERANCE = 0.03;
    /** Where a block of stone hangs under the stone half, so the ceiling round it is occluded. */
    private static final int BUMP = 3;
    /** The share of stone pixels the pack may draw brighter than Java by more than its usual margin. */
    private static final double UNOCCLUDED_SHARE = 0.01;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            int[] packed;
            try (VibrantShaders _ = VibrantShaders.choose(context)) {
                Stage.build(context, world, "spectator");
                world.getServer().runCommand("gamerule advance_time false");
                world.getServer().runCommand("fill " + -HALF_WIDTH + " " + Stage.FLOOR + " " + -HALF_WIDTH + " "
                    + HALF_WIDTH + " " + (CEILING + 1) + " " + HALF_WIDTH + " stone hollow");
                world.getServer().runCommand("fill " + -(HALF_WIDTH - 1) + " " + CEILING + " " + -(HALF_WIDTH - 1)
                    + " " + (HALF_WIDTH - 1) + " " + CEILING + " " + (HALF_WIDTH - 1) + " stone");
                world.getServer().runCommand("fill " + -(HALF_WIDTH - 1) + " " + CEILING + " " + -(HALF_WIDTH - 1)
                    + " -1 " + CEILING + " " + (HALF_WIDTH - 1) + " minecraft:oak_leaves[persistent=true]");
                world.getServer().runCommand("fill " + -(HALF_WIDTH - 1) + " " + (Stage.FLOOR + 1) + " "
                    + -(HALF_WIDTH - 1) + " " + (HALF_WIDTH - 1) + " " + (CEILING - 1) + " " + (HALF_WIDTH - 1)
                    + " light[level=15]");
                world.getServer().runCommand("setblock " + BUMP + " " + (CEILING - 1) + " 0 stone");
                context.runOnClient(client -> PlatformRender.hideHud(client, true));
                Worlds.waitForChunks(world);
                Stage.lookAt(context, new Vec3(0.5, CEILING, 0.5));
                context.waitTicks(10);
                packed = frame(context);
            }
            context.waitTicks(20);
            Worlds.waitForChunks(world);
            int[] java = frame(context);
            context.runOnClient(client -> PlatformRender.hideHud(client, false));

            List<Double> leaves = new ArrayList<>();
            List<Double> stone = new ArrayList<>();
            for (int index = 0; index < java.length; index++) {
                int red = java[index] >> 16 & 0xFF;
                int green = java[index] >> 8 & 0xFF;
                int blue = java[index] & 0xFF;
                double ratio = (packed[index] >> 8 & 0xFF) / (double) green;
                if (green >= 30 && green > 1.25 * red && green > 2 * blue) {
                    leaves.add(ratio);
                } else if (green >= 30 && Math.abs(red - green) <= 6 && Math.abs(blue - green) <= 6) {
                    stone.add(ratio);
                }
            }
            Assert.that(leaves.size() > 1000 && stone.size() > 1000,
                () -> "the frame shows " + leaves.size() + " leaf pixels and " + stone.size() + " stone pixels.");
            double stoneRatio = median(stone);
            double brighter = stone.stream().filter(ratio -> ratio > stoneRatio + 0.08).count() / (double) stone.size();
            Assert.that(brighter <= UNOCCLUDED_SHARE,
                () -> "a share of " + brighter + " of the stone pixels comes out brighter with Bedbug Vibrant than "
                    + "without it: the occlusion a terrain vertex brings in alpha is not folded back into its colour.");
            double lift = median(leaves) / stoneRatio;
            Assert.that(Math.abs(lift - LEAF_LIFT) <= TOLERANCE,
                () -> "an unoccluded down face of leaves comes out " + lift + " times as bright with Bedbug Vibrant "
                    + "as without it, against the stone beside it, where Bedrock's leaf shade (shade x occlusion)^0.8 "
                    + "gives " + LEAF_LIFT + " (stone ratio " + stoneRatio + ", " + leaves.size() + " leaf pixels).");
        }
    }

    private static double median(List<Double> values) {
        return values.stream().sorted().toList().get(values.size() / 2);
    }

    /** Every pixel of the frame drawn now, as ARGB, row by row. */
    private static int[] frame(ClientGameTestContext context) {
        AtomicReference<int[]> pixels = new AtomicReference<>();
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                int[] read = new int[image.getWidth() * image.getHeight()];
                for (int y = 0; y < image.getHeight(); y++) {
                    for (int x = 0; x < image.getWidth(); x++) read[y * image.getWidth() + x] = image.getPixel(x, y);
                }
                pixels.set(read);
            }
        }));
        context.waitFor(client -> pixels.get() != null);
        return pixels.get();
    }
}
