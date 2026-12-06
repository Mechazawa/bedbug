package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.water.WaterFrame;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.WaterMedia;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A wall seen from under water is seen through the water the pack describes.
 *
 * The test pack's `water/water.json` is the water of every biome, `minecraft:default_water`, holding
 * chlorophyll, dissolved organic matter and sediment. The player, a spectator so Java draws no
 * underwater overlay, stands in a closed stone room three and a half blocks from a wall of orange
 * concrete. A layer of light blocks before the wall lights it the same in air and in water, and the
 * room shuts the sky out. The wall's pixel is read with the room dry, and again with the room full
 * of water: the second has to be the first seen through that water over three and a half blocks,
 * by the frame's own numbers. With the option off the pixel is Java's own fogged wall.
 */
public final class WaterMediumClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    /** Two steps of an eight bit channel either way, for the rounding on each side of the pass. */
    private static final int CHANNEL_TOLERANCE = 3;
    /** From the eye at the middle of its block to the wall's face. */
    private static final float DISTANCE = 3.5f;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("fillbiome -12 108 -12 12 136 12 minecraft:plains");
            world.getServer().runCommand("fill -3 119 -2 3 125 5 minecraft:stone");
            world.getServer().runCommand("fill -2 120 -1 2 124 3 minecraft:air");
            world.getServer().runCommand("fill -2 120 4 2 124 4 minecraft:orange_concrete");
            world.getServer().runCommand("fill -2 120 3 2 124 3 minecraft:light[level=15]");
            context.runOnClient(client -> Platform.hideHud(client, true));
            context.runOnClient(client -> VibrantVisuals.WATER.option.set(true));
            context.waitTicks(20);
            Assert.that(context.computeOnClient(client -> WaterMedia.current() == null),
                () -> "the camera stands in air and the frame is seen through water.");
            int dry = centre(context, world);

            world.getServer().runCommand("fill -2 120 -1 2 124 2 minecraft:water");
            world.getServer().runCommand("fill -2 120 3 2 124 3 minecraft:light[level=15,waterlogged=true]");
            Worlds.waitForClient(context, client -> WaterMedia.current() != null, PATIENCE,
                () -> "the camera is under water in plains, whose water the test pack states, and no water"
                    + " medium is drawn.");
            context.waitTicks(20);
            int wet = centre(context, world);
            WaterFrame frame = context.computeOnClient(client -> WaterMedia.current());
            int expected = seen(frame, dry);
            Assert.that(within(wet, expected), () -> "the wall seen through the water is "
                + Integer.toHexString(wet & 0xFFFFFF) + " where the dry wall " + Integer.toHexString(dry & 0xFFFFFF)
                + " seen through " + DISTANCE + " blocks of it is " + Integer.toHexString(expected & 0xFFFFFF) + ".");

            context.runOnClient(client -> VibrantVisuals.WATER.option.set(false));
            Worlds.waitForClient(context, client -> WaterMedia.current() == null, PATIENCE,
                () -> "the water option is off and the frame is still seen through the pack's water.");
            int off = centre(context, world);
            Assert.that(!within(off, expected), () -> "with the option off the wall is "
                + Integer.toHexString(off & 0xFFFFFF) + ", which the pack's water alone would make it.");
            context.runOnClient(client -> Platform.hideHud(client, false));
        }
    }

    private static int seen(WaterFrame frame, int colour) {
        float[] seen = frame.seen(new float[] {(colour >> 16 & 0xFF) / 255f, (colour >> 8 & 0xFF) / 255f,
            (colour & 0xFF) / 255f}, DISTANCE);
        return Math.round(seen[0] * 255) << 16 | Math.round(seen[1] * 255) << 8 | Math.round(seen[2] * 255);
    }

    private static boolean within(int found, int expected) {
        return Math.abs((found >> 16 & 0xFF) - (expected >> 16 & 0xFF)) <= CHANNEL_TOLERANCE
            && Math.abs((found >> 8 & 0xFF) - (expected >> 8 & 0xFF)) <= CHANNEL_TOLERANCE
            && Math.abs((found & 0xFF) - (expected & 0xFF)) <= CHANNEL_TOLERANCE;
    }

    /** The pixel in the middle of the last frame drawn, read as the game's own screenshot key reads it. */
    private static int centre(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("time set noon");
        context.waitTicks(2);
        AtomicInteger pixel = new AtomicInteger();
        AtomicBoolean read = new AtomicBoolean();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (image) {
                pixel.set(image.getPixel(image.getWidth() / 2, image.getHeight() / 2));
            }
            read.set(true);
        }));
        context.waitFor(client -> read.get());
        return pixel.get();
    }
}
