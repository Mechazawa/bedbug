package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.ColourGrading;
import at.ioexception.mcaddon.client.render.SkyScattering;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

/**
 * The air lit round a high sun falls off with no step, under Bedbug Vibrant with every part of Vibrant
 * Visuals on.
 *
 * The player pushes `tp:glare`, an air that scatters every channel and none of it away, with a
 * Henyey-Greenstein asymmetry of 0.9, and looks at the sun late in the morning. The air the sun lights
 * round itself is brighter than the brightest light `generic` shows of Java's frame, so the pack hands
 * it on to the colour grade as a value above one, and the air further out as `generic` shows it; the
 * place where the two meet is a circle round the sun. Every pixel past {@link #CLEAR_OF_DISC} disc
 * widths from the middle of the sun may differ from the mean of the four beside it by at most
 * {@link #STEP_LIMIT} levels of luminance. When the top itself was handed on as one, the sixteen bit
 * target rounded the light just past the top to exactly one, which the grade read as Java's own white
 * and drew 25 percent brighter in linear light: a dotted circle one pixel wide, its pixels 21.5 levels
 * over the four beside them.
 *
 * With the sky scattering off the sky is Java's, and Java adds its own sun over it, glow and all, which
 * can take it past one. The grade reads a value past one as light past the top, and gives Java's colour
 * back only to a value at most one, so where Java's sky stood at one the glow drew a darker disc round
 * the sun, its stepped edge the glow's 32 texels. No pixel of that sky reaches the grade past one.
 */
public final class SunRingClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    private static final double STEP_LIMIT = 4;
    /** Where the frame is read from, in widths of the sun's disc from its middle, past the disc's corners. */
    private static final double CLEAR_OF_DISC = 2.5;
    /** The parts turned off to show Java's sky: the sky scattering, and the air, which lies over the sky. */
    private static final List<VibrantVisuals> JAVA_SKY_OFF = List.of(VibrantVisuals.SKY_SCATTERING,
        VibrantVisuals.VOLUMETRIC_FOG);

    @Override
    public void runTest(ClientGameTestContext context) {
        // Light past the top is what meets the air `generic` shows round the sun, which 26.1.2 stops at one.
        if (!VibrantShaders.available() || !VibrantShaders.SCENE_LIGHT_PAST_ONE) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("fillbiome -12 108 -12 19 136 19 minecraft:plains");
            world.getServer().runCommand("tick freeze");
            world.getServer().runCommand("time set 5300");
            world.getServer().runCommand("bedrock fog @a push tp:glare glare");
            CloudStatus clouds = context.computeOnClient(client -> client.options.cloudStatus().get());
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                client.options.cloudStatus().set(CloudStatus.OFF);
                Arrays.stream(VibrantVisuals.values()).forEach(part -> VibrantParts.set(part, true));
            });
            Worlds.waitForClient(context, client -> ColourGrading.current().toneMaps(), PATIENCE,
                () -> "the frame Bedbug Vibrant lights is not tone mapped.");

            Vec3 sun = context.computeOnClient(client -> {
                float[] toward = SkyScattering.around(client.level, Worlds.camera(client), 0).sky().sun().direction();
                return client.player.getEyePosition().add(new Vec3(toward[0], toward[1], toward[2]).scale(100));
            });
            shaders.pixelAt(sun);
            Step step = frame(context).largestStep();

            // The pack's state is written on the client's level tick, which a frozen server holds still.
            world.getServer().runCommand("tick unfreeze");
            context.runOnClient(client -> JAVA_SKY_OFF.forEach(part -> VibrantParts.set(part, false)));
            context.waitTicks(2);
            world.getServer().runCommand("tick freeze");
            shaders.pixelAt(sun);
            float javaSky = brightest(UngradedFrame.next(context));

            world.getServer().runCommand("bedrock fog @a pop glare");
            context.runOnClient(client -> {
                Arrays.stream(VibrantVisuals.values()).forEach(part -> VibrantParts.set(part, false));
                client.options.cloudStatus().set(clouds);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("tick unfreeze");
            Assert.that(step.size <= STEP_LIMIT, () -> "the air round the sun steps by " + step + ", over "
                + STEP_LIMIT + " levels of luminance.");
            Assert.that(javaSky <= 1, () -> "Java's sky and sun reach the grade at " + javaSky + ", past one.");
        }
    }

    /** A pixel of the frame and by how much its luminance differs from the mean of the four beside it. */
    private record Step(int x, int y, double size, double luminance, double around) {
        @Override
        public String toString() {
            return String.format("%.1f at pixel %d, %d: %.1f where the four beside it average %.1f", size, x, y,
                luminance, around);
        }
    }

    private record Frame(int width, int height, int[] pixels) {
        double luminance(int x, int y) {
            return VibrantShaders.luminance(pixels[y * width + x]);
        }

        /**
         * The width of the sun's disc in the middle of the frame, the run of pixels along the middle row
         * redder than they are blue, or a tenth of the frame's height where the middle shows no disc.
         */
        int discWidth() {
            int row = height / 2 * width + width / 2;
            long half = IntStream.range(0, width / 2).map(distance -> pixels[row + distance])
                .takeWhile(pixel -> (pixel >> 16 & 0xFF) - (pixel & 0xFF) > 20).count();
            return Math.max((int) half * 2, height / 10);
        }

        Step largestStep() {
            double clear = discWidth() * CLEAR_OF_DISC;
            Step largest = new Step(width / 2, height / 2, 0, 0, 0);
            for (int y = 1; y < height - 1; y++) {
                for (int x = 1; x < width - 1; x++) {
                    if (Math.hypot(x - width / 2.0, y - height / 2.0) < clear) continue;
                    double around = (luminance(x - 1, y) + luminance(x + 1, y) + luminance(x, y - 1)
                        + luminance(x, y + 1)) / 4;
                    double size = Math.abs(luminance(x, y) - around);
                    if (size > largest.size) largest = new Step(x, y, size, luminance(x, y), around);
                }
            }
            return largest;
        }
    }

    /** The brightest channel of any pixel of the frame the grade reads. */
    private static float brightest(UngradedFrame.Frame frame) {
        float brightest = 0;
        for (float channel : frame.pixels()) brightest = Math.max(brightest, channel);
        return brightest;
    }

    private static Frame frame(ClientGameTestContext context) {
        AtomicReference<Frame> read = new AtomicReference<>();
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                int width = image.getWidth();
                int height = image.getHeight();
                read.set(new Frame(width, height, IntStream.range(0, width * height)
                    .map(index -> image.getPixel(index % width, index / width)).toArray()));
            }
        }));
        context.waitFor(client -> read.get() != null);
        return read.get();
    }
}
