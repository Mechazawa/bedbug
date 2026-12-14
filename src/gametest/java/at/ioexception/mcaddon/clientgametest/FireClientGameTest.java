package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A burning player sees Java's fire over the view under Bedbug Vibrant, coloured and blended over the
 * world, and a burning mob is drawn in fire's colours.
 *
 * The player stands a block and a half from a wall that fills the view, with the colour grade, PBR and
 * sun shadows on, so the frame reaching the grade is encoded. The fire over the bottom of the view
 * is read off the final frame: where it changed the view it holds more red than blue, and the frames
 * over a white wall and over a blue one differ there, as the wall shows through the fire's alpha and
 * its gaps. A screen effect drawn into the encoded frame before the grade turns the whole frame black
 * and white.
 */
public final class FireClientGameTest implements FabricClientGameTest {
    private static final int WALL_Z = 2;
    private static final List<VibrantVisuals> PARTS =
        List.of(VibrantVisuals.COLOUR_GRADING, VibrantVisuals.PBR, VibrantVisuals.SUN_SHADOWS);
    /** A pixel whose luminance moves this far when the player burns is under the fire. */
    private static final double CHANGED = 30;
    private static final int RED = 16;
    private static final int BLUE = 0;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "survival");
            world.getServer().runCommand("effect give @a resistance infinite 255 true");
            world.getServer().runCommand("gamerule advance_time false");
            context.runOnClient(client -> Platform.hideHud(client, true));
            context.runOnClient(client -> PARTS.forEach(part -> VibrantParts.set(part, true)));
            Worlds.waitForChunks(world);

            int[][] white = framesBefore(context, world, "white_concrete");
            int[][] blue = framesBefore(context, world, "blue_concrete");
            int fiery = burningMob(context, world);

            context.runOnClient(client -> PARTS.forEach(part -> VibrantParts.set(part, false)));
            context.runOnClient(client -> Platform.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");

            assertOverlay(white, blue);
            Assert.that(fiery > 200, () -> "a burning pig shows " + fiery + " pixels holding more red than blue by"
                + " 60, so its fire is not drawn in fire's colours.");
        }
    }

    /** The plain and the burning frame over a wall of `wall`. */
    private static int[][] framesBefore(ClientGameTestContext context, TestSingleplayerContext world, String wall) {
        world.getServer().runCommand("fill -4 " + Stage.FLOOR + " " + WALL_Z + " 4 " + (Stage.FLOOR + 6) + " "
            + WALL_Z + " minecraft:" + wall);
        Stage.lookAt(context, new Vec3(0.5, Stage.FLOOR + 1 + 1.62, WALL_Z));
        burn(context, world, false);
        int[] plain = frame(context);
        burn(context, world, true);
        int[] burning = frame(context);
        burn(context, world, false);
        return new int[][] {plain, burning};
    }

    private static void assertOverlay(int[][] white, int[][] blue) {
        int width = white[0][0];
        int height = white[0][1];
        int changed = 0;
        int counted = 0;
        double redOverBlue = 0;
        double throughFire = 0;
        double plainDifference = 0;
        for (int down = height * 7 / 10; down < height * 19 / 20; down++) {
            for (int across = width / 10; across < width * 9 / 10; across++) {
                int index = 2 + down * width + across;
                counted++;
                throughFire += Math.abs(channel(white[1][index], RED) - channel(blue[1][index], RED));
                plainDifference += Math.abs(channel(white[0][index], RED) - channel(blue[0][index], RED));
                if (Math.abs(VibrantShaders.luminance(white[1][index]) - VibrantShaders.luminance(white[0][index]))
                    < CHANGED) continue;
                changed++;
                redOverBlue += channel(white[1][index], RED) - channel(white[1][index], BLUE);
            }
        }
        double share = (double) changed / counted;
        Assert.that(share > 0.02 && share < 0.98, () -> "burning changes " + share + " of the bottom of the view,"
            + " where Java's fire covers part of it and leaves gaps.");
        double meanRedOverBlue = redOverBlue / changed;
        Assert.that(meanRedOverBlue > 60, () -> "the fire over a white wall holds " + meanRedOverBlue + " more red"
            + " than blue a pixel, so it is not drawn in fire's colours.");
        double shown = throughFire / plainDifference;
        Assert.that(shown > 0.08, () -> "behind the fire a white and a blue wall differ by " + shown + " of what"
            + " they differ by without it, so the wall does not show through the fire.");
    }

    /** How many pixels round a burning pig hold more red than blue by 60. */
    private static int burningMob(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("fill -4 " + Stage.FLOOR + " " + WALL_Z + " 4 " + (Stage.FLOOR + 6) + " "
            + WALL_Z + " minecraft:air");
        world.getServer().runCommand("summon pig 0.5 " + (Stage.FLOOR + 1) + " 3.5 {NoAI:1b,Fire:32000s,"
            + "Invulnerable:1b,Rotation:[90f,0f]}");
        Stage.lookAt(context, new Vec3(0.5, Stage.FLOOR + 1.6, 3.5));
        context.waitTicks(10);
        int[] frame = frame(context);
        world.getServer().runCommand("kill @e[type=pig]");
        int width = frame[0];
        int height = frame[1];
        int fiery = 0;
        for (int down = height / 6; down < height * 5 / 6; down++) {
            for (int across = width / 3; across < width * 2 / 3; across++) {
                int pixel = frame[2 + down * width + across];
                if (channel(pixel, RED) - channel(pixel, BLUE) > 60) fiery++;
            }
        }
        return fiery;
    }

    private static void burn(ClientGameTestContext context, TestSingleplayerContext world, boolean burning) {
        world.getServer().runOnServer(server -> Stage.player(server).setRemainingFireTicks(burning ? 32000 : 0));
        context.waitFor(client -> client.player.isOnFire() == burning);
        context.waitTicks(10);
    }

    /** The final frame, exposed afresh, as {width, height, ARGB pixels row by row}. */
    private static int[] frame(ClientGameTestContext context) {
        VibrantShaders.exposeAfresh(context);
        context.waitTicks(3);
        AtomicReference<int[]> read = new AtomicReference<>();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (NativeImage owned = image) {
                int width = owned.getWidth();
                int height = owned.getHeight();
                int[] pixels = new int[2 + width * height];
                pixels[0] = width;
                pixels[1] = height;
                for (int down = 0; down < height; down++) {
                    for (int across = 0; across < width; across++) {
                        pixels[2 + down * width + across] = owned.getPixel(across, down);
                    }
                }
                read.set(pixels);
            }
        }));
        context.waitFor(client -> read.get() != null);
        return read.get();
    }

    private static int channel(int pixel, int shift) {
        return pixel >> shift & 0xFF;
    }
}
