package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.BlockLightQuality;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * A still camera over still blocks and still lights draws the same frame every time.
 *
 * The player stands in a closed room of white concrete whose floor holds 49 torches three blocks
 * apart, so every cell of the point light grid near the walls is reached by more lights than the 24
 * it keeps. Under Point Lights+ with the volumetric air, the scene light of a patch of the room is read
 * from many frames in a row, with Java's block light flicker held still and no particles, and no pixel
 * may move between them. A cell that kept whichever 24 lights the shadow pass met first kept a
 * different set from one frame to the next, and whole patches of wall lit and darkened.
 */
public final class LightFlickerClientGameTest implements FabricClientGameTest {
    private static final int FRAMES = 40;
    /** Every how many pixels across and down the patch is read. */
    private static final int STRIDE = 4;
    /** The share of the frame the patch covers, either way from the middle. */
    private static final double PATCH = 0.4;
    /** The most a pixel's scene light may move between frames, as a share of its mean. */
    private static final double STILL = 0.01;
    /** Scene light under which a pixel is read as black, in Bedrock's lux. */
    private static final double BLACK_LUX = 0.002;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            VibrantShaders.steadyLight = true;
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set midnight");
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                client.options.particles().set(ParticleStatus.MINIMAL);
            });

            int floor = Stage.FLOOR + 1;
            world.getServer().runCommand("fill -11 " + floor + " -11 11 " + (floor + 7) + " 11"
                + " minecraft:white_concrete hollow");
            for (int x = -9; x <= 9; x += 3) {
                for (int z = -9; z <= 9; z += 3) {
                    world.getServer().runCommand("setblock " + x + " " + (floor + 1) + " " + z + " minecraft:torch");
                }
            }
            world.getServer().runCommand("tp @a -8.5 " + (floor + 2) + " 0.5");
            context.waitFor(client -> client.player.getX() == -8.5);
            Worlds.waitForChunks(world);
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true);
                BlockLightQuality.OPTION.set(BlockLightQuality.POINT_SHADOWS);
            });
            Stage.lookAt(context, new Vec3(10.9, floor + 2.5, 0.5));
            context.waitTicks(20);
            context.runOnClient(client -> client.particleEngine.clearParticles());

            List<double[]> frames = new ArrayList<>();
            for (int frame = 0; frame < FRAMES; frame++) frames.add(patch(UngradedFrame.next(context)));

            context.runOnClient(client -> {
                BlockLightQuality.OPTION.set(BlockLightQuality.STANDARD);
                VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false);
                client.options.particles().set(ParticleStatus.ALL);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("fill -11 " + floor + " -11 11 " + (floor + 7) + " 11 minecraft:air");
            world.getServer().runCommand("gamerule advance_time true");

            int pixels = frames.getFirst().length;
            int moved = 0;
            double worst = 0;
            for (int pixel = 0; pixel < pixels; pixel++) {
                double least = Double.MAX_VALUE;
                double most = 0;
                double sum = 0;
                for (double[] frame : frames) {
                    least = Math.min(least, frame[pixel]);
                    most = Math.max(most, frame[pixel]);
                    sum += frame[pixel];
                }
                double share = (most - least) / (sum / frames.size() + BLACK_LUX);
                worst = Math.max(worst, share);
                if (share > STILL) moved++;
            }
            int movedPixels = moved;
            double worstShare = worst;
            Assert.that(movedPixels == 0, () -> movedPixels + " of " + pixels + " pixels of a still room lit by 49"
                + " torches moved by more than " + STILL + " of their scene light over " + FRAMES
                + " frames, the most by " + worstShare + ".");
        }
    }

    /** The scene luminance of every STRIDEth pixel of the middle of `frame`, in Bedrock's lux. */
    private static double[] patch(UngradedFrame.Frame frame) {
        int left = (int) (frame.width() * (0.5 - PATCH));
        int right = (int) (frame.width() * (0.5 + PATCH));
        int top = (int) (frame.height() * (0.5 - PATCH));
        int bottom = (int) (frame.height() * (0.5 + PATCH));
        List<Double> read = new ArrayList<>();
        for (int down = top; down < bottom; down += STRIDE) {
            for (int across = left; across < right; across += STRIDE) {
                float[] scene = frame.sceneAt(across, down);
                read.add(0.2126 * scene[0] + 0.7152 * scene[1] + 0.0722 * scene[2]);
            }
        }
        return read.stream().mapToDouble(Double::doubleValue).toArray();
    }
}
