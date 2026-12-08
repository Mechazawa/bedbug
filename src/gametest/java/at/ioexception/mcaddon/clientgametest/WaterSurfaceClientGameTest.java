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
 * The floor of a pool seen from the air under Fabulous graphics is seen through the water the pack
 * describes, under Java's own water surface.
 *
 * The test pack's `water/water.json` is the water of every biome. A spectator floats in a closed
 * stone room, looking straight down into a pool four blocks deep whose lowest layer is light blocks,
 * so the floor is lit the same dry and flooded and no sky reaches it. Java lays its water surface
 * over the floor as `floor (1 - a) + water`, a sum of the floor and the surface's own colour, and the
 * pass changes only the floor under it. So the floor is read dry and under water, orange and black,
 * with the option off, which gives `1 - a` and the surface's colour, and orange again with the option
 * on. The last has to be the dry orange floor seen through the water from the surface down, laid
 * under the same surface. The tick is frozen while the water is read, so the surface's animated
 * texture stands still.
 */
public final class WaterSurfaceClientGameTest implements FabricClientGameTest {
    /** Two steps of an eight bit channel either way, and one more for the measured share. */
    private static final int CHANNEL_TOLERANCE = 3;
    /** From a still source's surface, eight ninths up its block, down to the floor's top face. */
    private static final float DEPTH = 3 + 8 / 9f;
    private static final String FLOOR = "-2 113 -2 2 113 2 ";
    private static final int PATIENCE = 30;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("fillbiome -12 108 -12 12 136 12 minecraft:plains");
            world.getServer().runCommand("fill -3 112 -3 3 128 3 minecraft:stone");
            world.getServer().runCommand("fill -2 113 -2 2 127 2 minecraft:air");
            world.getServer().runCommand("fill -2 114 -2 2 114 2 minecraft:light[level=15]");
            world.getServer().runCommand("tp @a 0.5 121 0.5 0 90");
            context.waitFor(client -> client.player.getY() == 121 && client.player.getXRot() == 90);
            context.runOnClient(client -> {
                Platform.hideHud(client, true);
                VibrantVisuals.WATER.option.set(false);
            });
            Worlds.fabulous(context, true);

            int dryOrange = floor(context, world, "orange_concrete");
            int dryBlack = floor(context, world, "black_concrete");

            world.getServer().runCommand("fill -2 115 -2 2 117 2 minecraft:water");
            world.getServer().runCommand("fill -2 114 -2 2 114 2 minecraft:light[level=15,waterlogged=true]");
            context.waitTicks(40);
            world.getServer().runCommand("tick freeze");
            int wetBlack = floor(context, world, "black_concrete");
            int wetOrange = floor(context, world, "orange_concrete");

            context.runOnClient(client -> VibrantVisuals.WATER.option.set(true));
            Worlds.waitForClient(context, client -> WaterMedia.fromAbove() != null, 100,
                () -> "the camera stands in air over plains, whose water the test pack states, and no water"
                    + " is seen under the surface.");
            int seen = settled(context);
            WaterFrame frame = context.computeOnClient(client -> WaterMedia.fromAbove());

            //? if >=26.4 {
            /*// 26.4 lays the translucent layer over the rest inside the render pass that draws it, so the
            // floor stays Java's there.
            Assert.that(within(seen, wetOrange), () -> "the floor under the water surface is "
                + Integer.toHexString(seen & 0xFFFFFF) + " where Java shows it as "
                + Integer.toHexString(wetOrange & 0xFFFFFF) + ", and 26.4 has no place to draw the water under a"
                + " surface.");
            *///?} else {
            // The surface lets through the same share of whatever lies under it in every channel.
            float through = (float) ((wetOrange >> 16 & 0xFF) - (wetBlack >> 16 & 0xFF))
                / ((dryOrange >> 16 & 0xFF) - (dryBlack >> 16 & 0xFF));
            Assert.that(through > 0.1f && through < 0.6f, () -> "Java's water surface lets through " + through
                + " of the floor, which is not a water surface's share.");
            float[] dry = channels(dryOrange);
            float[] under = frame.seen(dry, DEPTH);
            int expected = 0;
            for (int channel = 0; channel < 3; channel++) {
                float wet = channels(wetOrange)[channel] + (under[channel] - dry[channel]) * through;
                expected = expected << 8 | Math.round(Math.clamp(wet, 0f, 1f) * 255);
            }
            int wanted = expected;
            Assert.that(within(seen, wanted), () -> "the floor under the water surface is "
                + Integer.toHexString(seen & 0xFFFFFF) + " where the dry floor "
                + Integer.toHexString(dryOrange & 0xFFFFFF) + " seen through " + DEPTH
                + " blocks of water under Java's surface, which shows the floor as "
                + Integer.toHexString(wetOrange & 0xFFFFFF) + ", is " + Integer.toHexString(wanted & 0xFFFFFF) + ".");
            Assert.that(!within(wetOrange, wanted), () -> "the pack's water changes the floor by less than the test"
                + " can see.");
            //?}

            world.getServer().runCommand("tick unfreeze");
            context.runOnClient(client -> {
                VibrantVisuals.WATER.option.set(false);
                Platform.hideHud(client, false);
            });
            Worlds.fabulous(context, false);
        }
    }

    /** Lays the floor in `block` and reads the floor's pixel once the client has drawn it. */
    private static int floor(ClientGameTestContext context, TestSingleplayerContext world, String block) {
        world.getServer().runCommand("fill " + FLOOR + "minecraft:" + block);
        context.waitFor(client -> client.level.getBlockState(new net.minecraft.core.BlockPos(0, 113, 0)).getBlock()
            == net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
                net.minecraft.resources.Identifier.withDefaultNamespace(block)));
        return settled(context);
    }

    /**
     * The middle pixel once two frames half a second apart agree, because a changed block, and every
     * block after a switch of the graphics, is drawn again only once its section is rebuilt.
     */
    private static int settled(ClientGameTestContext context) {
        int last = centre(context);
        for (int attempt = 0; attempt < PATIENCE; attempt++) {
            context.waitTicks(10);
            int now = centre(context);
            if (now == last) return now;
            last = now;
        }
        throw new AssertionError("the floor's pixel never settled.");
    }

    private static float[] channels(int colour) {
        return new float[] {(colour >> 16 & 0xFF) / 255f, (colour >> 8 & 0xFF) / 255f, (colour & 0xFF) / 255f};
    }

    private static boolean within(int found, int expected) {
        return Math.abs((found >> 16 & 0xFF) - (expected >> 16 & 0xFF)) <= CHANNEL_TOLERANCE
            && Math.abs((found >> 8 & 0xFF) - (expected >> 8 & 0xFF)) <= CHANNEL_TOLERANCE
            && Math.abs((found & 0xFF) - (expected & 0xFF)) <= CHANNEL_TOLERANCE;
    }

    /** The pixel in the middle of the last frame, read out of the main target. */
    private static int centre(ClientGameTestContext context) {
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
