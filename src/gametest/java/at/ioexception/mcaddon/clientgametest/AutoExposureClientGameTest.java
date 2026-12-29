package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.bedrock.grading.AutoExposure;
import at.ioexception.mcaddon.bedrock.grading.GradeUniforms;
import at.ioexception.mcaddon.bedrock.grading.BloomPyramid;
import at.ioexception.mcaddon.bedrock.grading.LocalExposure;
import at.ioexception.mcaddon.client.render.ColourGrading;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;

import java.util.concurrent.atomic.AtomicReference;

/**
 * A dim frame is exposed up toward Bedrock's middle grey once the grade in force tone maps.
 *
 * The player stands in a closed room of smooth stone lit by a light block of level 5, in `tp:glade`,
 * whose grade names `generic`. With the grading option off the frame is Java's, and its brightest
 * fifth stands well under what `generic` makes of the middle grey. With the option on, and some
 * seconds for the average to adapt, the middle pixel has to be Java's pixel through the glade's grade
 * at the average auto exposure takes of Java's frame, and brighter than the same grade leaves it at a
 * daylight frame's exposure, the local exposure reading Java's frame round the pixel as Bedrock's
 * does.
 */
public final class AutoExposureClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    /** Three steps of an eight bit channel, for the rounding on each side of the pass and the adaptation left. */
    private static final int CHANNEL_TOLERANCE = 3;
    /** Seconds to adapt: Bedrock moves the average `1 - e^-t` of the way in `t` seconds. */
    private static final long ADAPTING_NANOS = 8_000_000_000L;
    /** How many more reads Java's frame may take to settle, and how near two averages count as settled. */
    private static final int SETTLING_READS = 20;
    private static final float SETTLED_AVERAGE = 0.01f;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("fill -4 119 -4 4 125 4 minecraft:smooth_stone hollow");
            world.getServer().runCommand("setblock 0 124 0 minecraft:light[level=5]");
            world.getServer().runCommand("fillbiome -12 108 -12 19 136 19 tp:glade");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));
            Worlds.waitForChunks(world);
            Frame java = settled(context);
            Assert.that(java.average() < AutoExposure.MAX_AVERAGE / 2, () -> "the closed room's frame averages "
                + java.average() + ", too near the top clamp " + AutoExposure.MAX_AVERAGE + " to show the exposure.");

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.COLOUR_GRADING, true));
            Worlds.waitForClient(context, client -> ColourGrading.current().toneMaps(), PATIENCE,
                () -> "the player stands in tp:glade and the frame is not tone mapped.");
            long start = System.nanoTime();
            context.waitFor(client -> System.nanoTime() - start > ADAPTING_NANOS, 2000);
            int graded = settled(context).centre();

            GradeUniforms grade = context.computeOnClient(client -> ColourGrading.current());
            int exposed = pixel(grade.grade(red(java.centre()), green(java.centre()), blue(java.centre()),
                java.average(), java.surroundings(), java.bloom()));
            int daylight = pixel(grade.grade(red(java.centre()), green(java.centre()), blue(java.centre()),
                AutoExposure.MAX_AVERAGE, java.surroundings(), java.bloom()));
            Assert.that(within(graded, exposed), () -> "the middle of the exposed room is "
                + Integer.toHexString(graded) + " where the grade at the frame's average " + java.average()
                + " makes " + Integer.toHexString(exposed) + " of Java's " + Integer.toHexString(java.centre()) + ".");
            Assert.that((exposed & 0xFF) - (daylight & 0xFF) >= 10, () -> "exposing the room makes "
                + Integer.toHexString(exposed) + ", hardly brighter than the daylight exposure's "
                + Integer.toHexString(daylight) + ".");

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.COLOUR_GRADING, false));
            context.runOnClient(client -> PlatformRender.hideHud(client, false));
        }
    }

    /**
     * The middle pixel of a frame, the average auto exposure takes of it, the pixel's surroundings and
     * the bloom at it.
     */
    record Frame(int centre, float average, float surroundings, float[] bloom) {
        static Frame of(NativeImage image) {
            int[] pixels = new int[image.getWidth() * image.getHeight()];
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    pixels[y * image.getWidth() + x] = image.getPixel(x, y);
                }
            }
            int middleX = image.getWidth() / 2;
            int middleY = image.getHeight() / 2;
            BloomPyramid pyramid = new BloomPyramid(pixels, image.getWidth(), image.getHeight());
            float u = (middleX + 0.5f) / image.getWidth();
            float v = (middleY + 0.5f) / image.getHeight();
            return new Frame(image.getPixel(middleX, middleY) & 0xFFFFFF, AutoExposureClientGameTest.average(image),
                new LocalExposure(pyramid).surroundings(u, v), pyramid.bloom(u, v));
        }
    }

    /**
     * The frame once two frames ten ticks apart agree: on a slow renderer the light block's light and the
     * room's sections reach the frame a while after the blocks are set, and the exposure is still on its
     * way after the seconds given it.
     */
    private static Frame settled(ClientGameTestContext context) {
        Frame last = frame(context);
        for (int tries = 0; tries < SETTLING_READS; tries++) {
            context.waitTicks(10);
            Frame next = frame(context);
            if (within(next.centre(), last.centre()) && Math.abs(next.average() - last.average())
                <= SETTLED_AVERAGE * Math.max(next.average(), last.average())) {
                return next;
            }
            last = next;
        }
        return last;
    }

    /** The middle pixel of the last frame and what auto exposure and local exposure read of it. */
    private static Frame frame(ClientGameTestContext context) {
        context.waitTicks(2);
        AtomicReference<Frame> read = new AtomicReference<>();
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                read.set(Frame.of(image));
            }
        }));
        context.waitFor(client -> read.get() != null);
        return read.get();
    }

    /**
     * The average `exposure.glsl` takes of a frame: 64 by 36 samples at the middles of as many cells,
     * each filtered between its four nearest pixels as the eight bit frame stores them and weighed by
     * its distance from the middle.
     */
    static float average(NativeImage image) {
        int across = 64;
        int down = 36;
        float[] luminances = new float[across * down];
        for (int row = 0; row < down; row++) {
            for (int column = 0; column < across; column++) {
                float x = (column + 0.5f) / across * image.getWidth() - 0.5f;
                float y = (row + 0.5f) / down * image.getHeight() - 0.5f;
                float[] shown = new float[3];
                for (int channel = 0; channel < 3; channel++) {
                    shown[channel] = Srgb.decode(filtered(image, x, y, 16 - channel * 8) / 255f);
                }
                luminances[row * across + column] = AutoExposure.luminance(AutoExposure.scene(shown));
            }
        }
        return AutoExposure.average(luminances, across);
    }

    private static float filtered(NativeImage image, float x, float y, int shift) {
        int left = (int) Math.floor(x);
        int top = (int) Math.floor(y);
        float across = x - left;
        float down = y - top;
        float upper = channel(image, left, top, shift) * (1 - across) + channel(image, left + 1, top, shift) * across;
        float lower = channel(image, left, top + 1, shift) * (1 - across)
            + channel(image, left + 1, top + 1, shift) * across;
        return upper * (1 - down) + lower * down;
    }

    private static int channel(NativeImage image, int x, int y, int shift) {
        return image.getPixel(Math.clamp(x, 0, image.getWidth() - 1), Math.clamp(y, 0, image.getHeight() - 1))
            >> shift & 0xFF;
    }


    private static float red(int pixel) {
        return (pixel >> 16 & 0xFF) / 255f;
    }

    private static float green(int pixel) {
        return (pixel >> 8 & 0xFF) / 255f;
    }

    private static float blue(int pixel) {
        return (pixel & 0xFF) / 255f;
    }

    private static int pixel(float[] graded) {
        return Math.round(graded[0] * 255) << 16 | Math.round(graded[1] * 255) << 8 | Math.round(graded[2] * 255);
    }

    private static boolean within(int found, int expected) {
        return Math.abs((found >> 16 & 0xFF) - (expected >> 16 & 0xFF)) <= CHANNEL_TOLERANCE
            && Math.abs((found >> 8 & 0xFF) - (expected >> 8 & 0xFF)) <= CHANNEL_TOLERANCE
            && Math.abs((found & 0xFF) - (expected & 0xFF)) <= CHANNEL_TOLERANCE;
    }
}
