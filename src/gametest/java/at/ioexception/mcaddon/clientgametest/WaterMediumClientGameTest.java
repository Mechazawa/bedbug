package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.water.WaterFrame;
import at.ioexception.mcaddon.client.render.UnderwaterSky;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.WaterMedia;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A wall seen from under water is seen through the water the pack describes.
 *
 * The test pack's `water/water.json` is the water of every biome, `minecraft:default_water`, holding
 * chlorophyll, dissolved organic matter and sediment. The player, a spectator so Java draws no
 * underwater overlay, stands in a stone room open to the sky at noon, three and a half blocks from a
 * wall of orange concrete. The wall's pixel is read with the room dry, and again with the room full
 * of water: the second has to be the first seen through that water over three and a half blocks, by
 * the frame's own numbers. Every block of the water is open to the sky straight above, so all of it
 * takes the sun, and the sky's light from all around is that at the camera's sky level. With half
 * the room turned into `tp:glade`, whose water is another, the water is the blend of the two by
 * where the camera stands. With the option off the pixel is Java's own fogged wall.
 */
public final class WaterMediumClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    /** Ticks the sky's colour takes to settle once the eyes are under water, and a second more. */
    private static final int SETTLING = 31 * 20;
    /** Two steps of an eight bit channel either way, for the rounding on each side of the pass. */
    private static final int CHANNEL_TOLERANCE = 3;
    /** From the eye at the middle of its block to the wall's face. */
    private static final float DISTANCE = 3.5f;
    /** Just over the floor of a pool fifteen blocks deep, so the floor is near enough to show through. */
    private static final Vec3 DEEP_EYE = new Vec3(24.5, 141.6, -2.9);
    private static final Vec3 DEEP_FLOOR = new Vec3(24.5, 141, 0.5);

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("fillbiome -12 108 -12 12 136 12 minecraft:plains");
            world.getServer().runCommand("fill -3 119 -2 3 125 5 minecraft:stone");
            world.getServer().runCommand("fill -2 120 -1 2 125 3 minecraft:air");
            world.getServer().runCommand("fill -2 120 4 2 124 4 minecraft:orange_concrete");
            context.runOnClient(client -> Platform.hideHud(client, true));
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.WATER, true));
            context.waitTicks(20);
            Assert.that(context.computeOnClient(client -> WaterMedia.current() == null),
                () -> "the camera stands in air and the frame is seen through water.");
            int dry = centre(context, world);

            world.getServer().runCommand("fill -2 120 -1 2 124 3 minecraft:water");
            Worlds.waitForClient(context, client -> WaterMedia.current() != null, PATIENCE,
                () -> "the camera is under water in plains, whose water the test pack states, and no water"
                    + " medium is drawn.");
            Worlds.waitForClient(context, client -> UnderwaterSky.underWater() && UnderwaterSky.settled(), SETTLING,
                () -> "the sky's colour under water never settled.");
            context.waitTicks(20);
            int wet = centre(context, world);
            WaterFrame frame = context.computeOnClient(client -> WaterMedia.current());
            // The test pack's default water read off Bedrock's tables (WaterSettings): chlorophyll 1.4,
            // CDOM 1 (under 4, nothing), sediment 0.5 and a colour contribution of 0.02.
            float[] extinction = {0.87508f, 0.71831f, 1.02604f};
            float[] albedo = {0.41843f, 0.62026f, 0.55874f};
            for (int channel = 0; channel < 3; channel++) {
                Assert.near(frame.extinction()[channel], extinction[channel], 1e-4f,
                    "the default water's extinction in channel " + channel);
                Assert.near(frame.albedo()[channel], albedo[channel], 1e-4f,
                    "the default water's albedo in channel " + channel);
            }
            Assert.near(frame.volumeExtinction(), 0.77386f, 1e-4f, "the default water's volume extinction");
            int expected = seen(context, frame, dry, DISTANCE);
            Assert.that(within(wet, expected), () -> "the wall seen through the water is "
                + Integer.toHexString(wet & 0xFFFFFF) + " where the dry wall " + Integer.toHexString(dry & 0xFFFFFF)
                + " seen through " + DISTANCE + " blocks of it is " + Integer.toHexString(expected & 0xFFFFFF) + ".");
            border(context, world, frame, dry);

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.WATER, false));
            Worlds.waitForClient(context, client -> WaterMedia.current() == null, PATIENCE,
                () -> "the water option is off and the frame is still seen through the pack's water.");
            int off = centre(context, world);
            Assert.that(!within(off, expected), () -> "with the option off the wall is "
                + Integer.toHexString(off & 0xFFFFFF) + ", which the pack's water alone would make it.");

            deepFloor(context, world);
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.WATER, false);
                Platform.hideHud(client, false);
            });
        }
    }

    /**
     * The camera stands at x 0.5, between the cell west of x 0, whose middle is x -2, and the cell
     * east of it, whose middle is x 2. With plains to the west and `tp:glade`, whose water is the test
     * pack's `tp:murk`, to the east, the water the camera is in is three eighths of the plains' and
     * five eighths of the glade's in every number, and the wall is seen through that.
     */
    private static void border(ClientGameTestContext context, TestSingleplayerContext world, WaterFrame plains,
        int dry) {
        world.getServer().runCommand("fillbiome -12 108 -12 12 136 12 tp:glade");
        Worlds.waitForClient(context, client -> WaterMedia.current() != null
            && WaterMedia.current().volumeExtinction() != plains.volumeExtinction(), PATIENCE,
            () -> "the camera is under water in tp:glade and the water is still the plains'.");
        context.waitTicks(10);
        WaterFrame glade = context.computeOnClient(client -> WaterMedia.current());

        world.getServer().runCommand("fillbiome -12 108 -12 -1 136 12 minecraft:plains");
        Worlds.waitForClient(context, client -> WaterMedia.current() != null
            && WaterMedia.current().volumeExtinction() != glade.volumeExtinction(), PATIENCE,
            () -> "the plains west of the camera never reached the water it is in.");
        context.waitTicks(10);
        WaterFrame blended = context.computeOnClient(client -> WaterMedia.current());
        WaterFrame expected = new WaterFrame(mix(plains.extinction(), glade.extinction()),
            mix(plains.albedo(), glade.albedo()),
            mix(new float[] {plains.volumeExtinction()}, new float[] {glade.volumeExtinction()})[0], plains.reach(),
            blended.light());
        for (int channel = 0; channel < 3; channel++) {
            Assert.near(blended.extinction()[channel], expected.extinction()[channel], 1e-3f,
                "the extinction at the border in channel " + channel);
            Assert.near(blended.albedo()[channel], expected.albedo()[channel], 1e-3f,
                "the albedo at the border in channel " + channel);
        }
        Assert.near(blended.volumeExtinction(), expected.volumeExtinction(), 1e-3f,
            "the volume's extinction at the border");

        int wet = centre(context, world);
        int wanted = seen(context, expected, dry, DISTANCE);
        Assert.that(within(wet, wanted), () -> "the wall seen through the water at the border is "
            + Integer.toHexString(wet & 0xFFFFFF) + " where the blend of the two waters makes it "
            + Integer.toHexString(wanted & 0xFFFFFF) + ".");
        Assert.that(!within(seen(context, plains, dry, DISTANCE), wanted)
            && !within(seen(context, glade, dry, DISTANCE), wanted),
            () -> "the two waters are too alike for the test to tell their blend from either.");
        world.getServer().runCommand("fillbiome -12 108 -12 12 136 12 minecraft:plains");
    }

    private static float[] mix(float[] west, float[] east) {
        float[] mixed = new float[west.length];
        for (int index = 0; index < west.length; index++) {
            mixed[index] = west[index] * 3 / 8f + east[index] * 5 / 8f;
        }
        return mixed;
    }

    /**
     * The water over a sand floor fifteen blocks down in a pool open to the sky, seen from just over the
     * floor, is lit by the sun where it reaches and by the sky's light from all around at the camera's
     * own sky level, which Java's light engine gives fourteen blocks down. The test pack's water is
     * murky, so the floor itself shows through it at no more than a step of a channel.
     */
    private static void deepFloor(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("fillbiome 16 136 -8 32 160 8 minecraft:plains");
        world.getServer().runCommand("fill 20 139 -4 28 155 4 minecraft:stone");
        world.getServer().runCommand("fill 21 140 -3 27 140 3 minecraft:sand");
        world.getServer().runCommand("fill 21 141 -3 27 155 3 minecraft:air");
        world.getServer().runCommand("tp @a 24.5 " + (DEEP_EYE.y - 1.62) + " " + DEEP_EYE.z);
        context.waitFor(client -> client.player.getEyePosition().distanceTo(DEEP_EYE) < 1e-3);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.WATER, true));
        int dry = settled(context, world);

        world.getServer().runCommand("fill 21 141 -3 27 155 3 minecraft:water");
        Worlds.waitForClient(context, client -> WaterMedia.current() != null, PATIENCE,
            () -> "the camera is under water in plains, whose water the test pack states, and no water"
                + " medium is drawn.");
        int wet = settled(context, world);
        float distance = (float) DEEP_EYE.distanceTo(DEEP_FLOOR);
        int expected = seen(context, context.computeOnClient(client -> WaterMedia.current()), dry, distance);
        Assert.that(within(wet, expected), () -> "the floor fifteen blocks down is "
            + Integer.toHexString(wet & 0xFFFFFF) + " where the floor in daylight "
            + Integer.toHexString(dry & 0xFFFFFF) + " seen through " + distance + " blocks of water is "
            + Integer.toHexString(expected & 0xFFFFFF) + ".");
    }

    /** The middle pixel, looking at the deep floor, once two frames half a second apart agree. */
    private static int settled(ClientGameTestContext context, TestSingleplayerContext world) {
        Stage.lookAt(context, DEEP_FLOOR);
        int last = centre(context, world);
        for (int attempt = 0; attempt < PATIENCE; attempt++) {
            context.waitTicks(10);
            int now = centre(context, world);
            if (now == last) return now;
            last = now;
        }
        throw new AssertionError("the deep floor's pixel never settled.");
    }

    /**
     * A pixel of the colour `colour` seen `distance` blocks through the frame's water, looking the way
     * the camera looks, where the sun reaches every block of the water.
     */
    private static int seen(ClientGameTestContext context, WaterFrame frame, int colour, float distance) {
        float[] source = context.computeOnClient(client -> {
            Vec3 look = client.player.getLookAngle();
            return frame.light().source(new float[] {(float) look.x, (float) look.y, (float) look.z}, 1);
        });
        float[] seen = frame.seenFromWithin(new float[] {(colour >> 16 & 0xFF) / 255f, (colour >> 8 & 0xFF) / 255f,
            (colour & 0xFF) / 255f}, distance, source);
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
