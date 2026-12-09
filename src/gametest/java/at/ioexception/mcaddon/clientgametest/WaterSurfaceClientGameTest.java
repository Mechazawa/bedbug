package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.water.WaterFrame;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.WaterMedia;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

/**
 * The floor of a pool seen from the air under Fabulous graphics is seen through the water the pack
 * describes, under Bedrock's water surface up to 26.2 and under Java's own on 26.3, and a pool past
 * Java's fog is the fog's colour. Each view takes the water of the place it meets the surface.
 *
 * The test pack's `water/water.json` is the water of plains. A spectator floats in a closed stone room over a pool four
 * blocks deep whose lowest layer is light blocks, so the floor is lit the same dry and flooded and no sky reaches it.
 * The pool spans the corner of four chunks and is flooded once they have loaded, and the floor is read straight down
 * and at a slant into the chunk west and north of the camera's. Java lays its water surface over the floor as `floor (1
 * - a) + water`, a sum of the floor and the surface's own colour, and the pass changes only the floor under it. So the
 * floor is read dry and under water, orange and black, with the option off, which gives `1 - a` and the surface's
 * colour, and orange again with the option on. Up to 26.2 the last has to be the dry orange floor seen through the
 * water from the surface down, of which the surface lets `0.98 - 0.98 (1 - N.V)^5` through. No sky reaches the room, so
 * the surface reflects nothing and the sun reaches none of the water. The water is lit by Java's light map at the block
 * light of each place, which falls from 15 at the light blocks to 11 over the surface, so the floor has to lie between
 * the floor seen through water lit at those two. On 26.3 it has to be that floor under Java's surface. The tick is
 * frozen while the water is read, so the surface's animated texture stands still. The pool is read again with
 * `tp:glade`, whose water is the test pack's `tp:murk`, west of x 0: the slanted view meets the surface mostly over
 * glade, the camera stands mostly over plains, and the floor there has to be seen through the water of the surface's
 * place. On 26.3 Java's own surface lets too little of the floor through to tell the two waters apart.
 *
 * The far pool lies under the open sky more than the render distance below the camera, so Java's
 * fog hides it whole, and it has to look the same with the option on as with it off.
 */
public final class WaterSurfaceClientGameTest implements FabricClientGameTest {
    /** Two steps of an eight bit channel either way, and one more for the measured share. */
    private static final int CHANNEL_TOLERANCE = 3;
    /** From a still source's surface, eight ninths up its block, down to the floor's top face. */
    private static final float DEPTH = 3 + 8 / 9f;
    /** The height of the water's surface. */
    private static final double SURFACE = 114 + DEPTH;
    private static final String FLOOR = "-2 113 -2 2 113 2 ";
    private static final int PATIENCE = 30;
    /**
     * Where on the floor's top face the camera looks: straight down, and into the chunk west and
     * north of the camera's, whose columns lie below the camera's column in the water tops texture.
     */
    private static final Vec3[] VIEWS = {new Vec3(0.5, 114, 0.5), new Vec3(-1.5, 114, -1.5)};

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

            pool(context, world, false);
            // Glade west of x 0, whose water is the test pack's tp:murk: the slanted view's surface lies
            // mostly over glade cells, the camera mostly over plains ones.
            world.getServer().runCommand("fillbiome -12 108 -12 -1 136 12 tp:glade");
            world.getServer().runCommand("fill -2 115 -2 2 117 2 minecraft:air");
            world.getServer().runCommand("fill -2 114 -2 2 114 2 minecraft:light[level=15]");
            context.runOnClient(client -> VibrantVisuals.WATER.option.set(false));
            pool(context, world, true);

            farPool(context, world);
            context.runOnClient(client -> {
                VibrantVisuals.WATER.option.set(false);
                Platform.hideHud(client, false);
            });
            Worlds.fabulous(context, false);
        }
    }

    /**
     * Reads the pool's floor dry, under water with the option off and with it on, in each view, and
     * asks that the last is the floor seen through the water of the place the view meets the surface.
     * With `border`, the slanted view's water is also not the water around the camera.
     */
    private static void pool(ClientGameTestContext context, TestSingleplayerContext world, boolean border) {
        int[] dryOrange = floor(context, world, "orange_concrete");
        int[] dryBlack = floor(context, world, "black_concrete");

        world.getServer().runCommand("fill -2 115 -2 2 117 2 minecraft:water");
        world.getServer().runCommand("fill -2 114 -2 2 114 2 minecraft:light[level=15,waterlogged=true]");
        context.waitTicks(40);
        world.getServer().runCommand("tick freeze");
        int[] wetBlack = floor(context, world, "black_concrete");
        int[] wetOrange = floor(context, world, "orange_concrete");

        context.runOnClient(client -> VibrantVisuals.WATER.option.set(true));
        Worlds.waitForClient(context, client -> WaterMedia.fromAbove() != null, 100,
            () -> "the camera stands in air over a pool whose water the test pack states, and no water is"
                + " seen under the surface.");
        WaterMedia.Above water = context.computeOnClient(client -> WaterMedia.fromAbove());
        for (int view = 0; view < VIEWS.length; view++) {
            double path = path(context, VIEWS[view]);
            Vec3 surface = surface(context, VIEWS[view]);
            WaterFrame frame = context.computeOnClient(client -> water.at(surface.x, surface.z));
            int seen = settled(context, VIEWS[view]);
            //? if >=26.4 {
            /*// 26.4 lays the translucent layer over the rest inside the render pass that draws it, so the
            // floor stays Java's there.
            int java = wetOrange[view];
            Assert.that(within(seen, java), () -> "the floor under the water surface is "
                + Integer.toHexString(seen & 0xFFFFFF) + " where Java shows it as "
                + Integer.toHexString(java & 0xFFFFFF) + ", and 26.4 has no place to draw the water under a"
                + " surface.");
            *///?} else {
            String where = "at " + VIEWS[view].x + " " + VIEWS[view].z;
            // The surface lets through the same share of whatever lies under it in every channel.
            float through = (float) ((wetOrange[view] >> 16 & 0xFF) - (wetBlack[view] >> 16 & 0xFF))
                / ((dryOrange[view] >> 16 & 0xFF) - (dryBlack[view] >> 16 & 0xFF));
            Assert.that(through > 0.1f && through < 0.6f, () -> "Java's water surface lets through " + through
                + " of the floor " + where + ", which is not a water surface's share.");
            float[] dry = channels(dryOrange[view]);
            // Java's own surface on 26.3 lets too little of the dim floor through for the two waters to
            // tell apart, so only the bounds are asserted there.
            //? if >=26.3 {
            /*float[] java = channels(wetOrange[view]);
            boolean waterTold = false;
            *///?} else {
            float transmitted = bedrockThrough(context, VIEWS[view]);
            boolean waterTold = true;
            //?}
            double travelled = path;
            float[] dimmest = context.computeOnClient(client -> JavaLightmap.ambient(client, 0, 11));
            float[] brightest = context.computeOnClient(client -> JavaLightmap.ambient(client, 0, 15));
            BiFunction<WaterFrame, float[], Integer> floorThrough = (seenThrough, ambient) -> {
                float[] under = seenThrough.seen(dry, (float) travelled, ambient);
                int expected = 0;
                for (int channel = 0; channel < 3; channel++) {
                    //? if >=26.3 {
                    /*float wet = java[channel] + (under[channel] - dry[channel]) * through;
                    *///?} else {
                    float wet = encode(decode(under[channel]) * transmitted);
                    //?}
                    expected = expected << 8 | Math.round(Math.clamp(wet, 0f, 1f) * 255);
                }
                return expected;
            };
            int dim = floorThrough.apply(frame, dimmest);
            int wanted = floorThrough.apply(frame, brightest);
            int javaPixel = wetOrange[view];
            int dryPixel = dryOrange[view];
            Assert.that(between(seen, dim, wanted), () -> "the floor under the water surface " + where + " is "
                + Integer.toHexString(seen & 0xFFFFFF) + " where the dry floor "
                + Integer.toHexString(dryPixel & 0xFFFFFF) + " seen through " + path
                + " blocks of water and its surface, where Java shows the floor as "
                + Integer.toHexString(javaPixel & 0xFFFFFF) + ", lies between " + Integer.toHexString(dim & 0xFFFFFF)
                + " and " + Integer.toHexString(wanted & 0xFFFFFF) + ".");
            Assert.that(!within(javaPixel, wanted), () -> "the pack's water changes the floor " + where
                + " by less than the test can see.");
            if (border && view == 1 && waterTold) {
                Vec3 eye = context.computeOnClient(client -> client.player.getEyePosition());
                int camera = floorThrough.apply(context.computeOnClient(client -> water.at(eye.x, eye.z)), brightest);
                Assert.that(!within(camera, wanted), () -> "the water at the surface " + where
                    + " is too like the water around the camera for the test to tell them apart: the floor would be "
                    + Integer.toHexString(camera & 0xFFFFFF) + " through the camera's water and "
                    + Integer.toHexString(wanted & 0xFFFFFF) + " through the surface's.");
            }
            //?}
        }
        world.getServer().runCommand("tick unfreeze");
    }

    /** Where the ray to `target` meets the water's surface. */
    private static Vec3 surface(ClientGameTestContext context, Vec3 target) {
        Vec3 eye = context.computeOnClient(client -> client.player.getEyePosition());
        Vec3 ray = target.subtract(eye);
        return eye.add(ray.scale((SURFACE - eye.y) / ray.y));
    }

    /**
     * A pool under the open sky, more than the render distance below the camera, looks the same with
     * the option on as Java draws it: the colour of the fog that hides it.
     */
    private static void farPool(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("fill 23 99 -3 29 170 3 minecraft:air");
        world.getServer().runCommand("fill 23 99 -3 29 110 3 minecraft:stone");
        world.getServer().runCommand("fill 24 100 -2 28 110 2 minecraft:water");
        world.getServer().runCommand("tp @a 26.5 160 0.5 0 90");
        context.waitFor(client -> client.player.getY() == 160 && client.player.getXRot() == 90);
        int renderDistance = context.computeOnClient(client -> client.options.renderDistance().get());
        context.runOnClient(client -> {
            client.options.renderDistance().set(2);
            VibrantVisuals.WATER.option.set(false);
        });
        context.waitTicks(40);
        world.getServer().runCommand("tick freeze");
        Vec3 pool = new Vec3(26.5, 105, 0.5);
        int java = settled(context, pool);
        context.runOnClient(client -> VibrantVisuals.WATER.option.set(true));
        Worlds.waitForClient(context, client -> WaterMedia.fromAbove() != null, 100,
            () -> "the camera stands in the open air over a pool, and no water is seen under its surface.");
        int seen = settled(context, pool);
        world.getServer().runCommand("tick unfreeze");
        context.runOnClient(client -> client.options.renderDistance().set(renderDistance));
        //? if <26.4 {
        Assert.that(within(seen, java), () -> "a pool past the fog is " + Integer.toHexString(seen & 0xFFFFFF)
            + " where Java draws it in the fog's colour, " + Integer.toHexString(java & 0xFFFFFF) + ".");
        //?}
    }

    /** The share of what lies under it Bedrock's water surface lets through toward the camera. */
    private static float bedrockThrough(ClientGameTestContext context, Vec3 target) {
        Vec3 ray = target.subtract(context.computeOnClient(client -> client.player.getEyePosition())).normalize();
        return 0.98f - 0.98f * (float) Math.pow(1 + ray.y, 5);
    }

    private static float decode(float value) {
        return value <= 0.04045f ? value / 12.92f : (float) Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static float encode(float value) {
        return value <= 0.0031308f ? value * 12.92f : (float) (Math.pow(value, 1 / 2.4) * 1.055 - 0.055);
    }

    /** Lays the floor in `block` and reads the floor's pixel in each view once the client has drawn it. */
    private static int[] floor(ClientGameTestContext context, TestSingleplayerContext world, String block) {
        world.getServer().runCommand("fill " + FLOOR + "minecraft:" + block);
        context.waitFor(client -> client.level.getBlockState(new BlockPos(0, 113, 0)).getBlock()
            == BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(block)));
        int[] pixels = new int[VIEWS.length];
        for (int view = 0; view < VIEWS.length; view++) {
            pixels[view] = settled(context, VIEWS[view]);
        }
        return pixels;
    }

    /** How far the ray to `target` runs from the water's surface down to the floor. */
    private static double path(ClientGameTestContext context, Vec3 target) {
        Vec3 ray = target.subtract(context.computeOnClient(client -> client.player.getEyePosition()));
        return DEPTH * ray.length() / -ray.y;
    }

    /**
     * The middle pixel, looking at `target`, once two frames half a second apart agree, because a
     * changed block, and every block after a switch of the graphics, is drawn again only once its
     * section is rebuilt.
     */
    private static int settled(ClientGameTestContext context, Vec3 target) {
        Stage.lookAt(context, target);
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

    /** Whether every channel lies between the two colours', give or take the tolerance. */
    private static boolean between(int found, int one, int other) {
        for (int shift = 0; shift <= 16; shift += 8) {
            int channel = found >> shift & 0xFF;
            int low = Math.min(one >> shift & 0xFF, other >> shift & 0xFF);
            int high = Math.max(one >> shift & 0xFF, other >> shift & 0xFF);
            if (channel < low - CHANNEL_TOLERANCE || channel > high + CHANNEL_TOLERANCE) return false;
        }
        return true;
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
