package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.stream.IntStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The water is lit where the light is, as Bedrock lights each cell of its volume: by the sun where the
 * sun reaches into the water and by the light of the place.
 *
 * A spectator floats under water in a wide stone room flooded to its roof, in the middle of its width,
 * looking along it at noon. A hole in the roof beside the camera on one side opens the water under it
 * to the sky. The view is read turned the same way to that side and to the other, which passes only
 * under the roof: the water is the test pack's murky `minecraft:default_water`, so either view is
 * all water a few blocks on, and a light the same all over would draw both alike. The view through the
 * water under the hole has to be the brighter. It is read with Bedbug Vibrant, first with Sun Shadows
 * off, where the sun is found by walking the blocks toward it (`waterSunTrace`), and then on, where the
 * shadow map decides.
 *
 * Then a pool in the open, out past the blocks `WaterLight` holds around the camera, is seen from high
 * above the stage at noon with Sun Shadows off. The image holds each block at its place modulo its
 * side, so its half of the pool on one side lies where a solid block of stone stands a side nearer, and
 * the other half where open air does. Both halves are open to the sky and have to be drawn alike, read
 * as the mean of twelve points each, since the test pack's waves move the surface.
 */
public final class WaterLightClientGameTest implements FabricClientGameTest {
    /** In steps of eight bits of luminance. */
    private static final double BRIGHTER = 10;
    private static final int FLOOR = Stage.FLOOR;
    private static final Vec3 EYE = new Vec3(0.5, FLOOR + 5.6, 0.5);
    /** `WaterLight`'s side, in blocks. */
    private static final int SIDE = 80;
    /** The pool's middle across, past the blocks the image holds around a camera over the stage. */
    private static final int POOL_X = 56;
    private static final Vec3 HIGH_EYE = new Vec3(0.5, FLOOR + 30.6, 0.5);
    /** In steps of eight bits of luminance. */
    private static final double ALIKE = 3;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("fillbiome -20 100 -20 20 150 40 minecraft:plains");
            world.getServer().runCommand("fill -16 " + FLOOR + " -2 16 " + (FLOOR + 10) + " 31 minecraft:stone");
            world.getServer().runCommand("fill -15 " + (FLOOR + 1) + " -1 15 " + (FLOOR + 9) + " 30 minecraft:water");
            world.getServer().runCommand("fill 1 " + (FLOOR + 10) + " 1 3 " + (FLOOR + 10) + " 4 minecraft:air");
            world.getServer().runCommand("tp @a " + EYE.x + " " + (EYE.y - 1.62) + " " + EYE.z);
            context.waitFor(client -> client.player.getEyePosition().distanceTo(EYE) < 1e-3);
            context.runOnClient(client -> {
                Platform.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.WATER, true);
            });
            Worlds.waitForChunks(world);
            context.waitTicks(20);

            compare(context, world, "with Bedbug Vibrant and no shadow map");
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
            context.waitTicks(20);
            compare(context, world, "with Bedbug Vibrant and Sun Shadows");
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
            farPool(context, world, shaders);
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.WATER, false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    /** The two halves of a pool past the image's blocks, one a side from stone and one from air. */
    private static void farPool(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        int west = POOL_X - 4;
        int east = POOL_X + 4;
        world.getServer().runCommand("fillbiome " + (west - 1) + " 100 -6 " + (east + 1) + " 150 6 minecraft:plains");
        world.getServer().runCommand("fill " + (west - 1) + " " + FLOOR + " -6 " + (east + 1) + " " + (FLOOR + 4)
            + " 6 minecraft:stone");
        world.getServer().runCommand("fill " + west + " " + (FLOOR + 1) + " -5 " + east + " " + (FLOOR + 4)
            + " 5 minecraft:water");
        world.getServer().runCommand("fill " + (west - SIDE) + " " + (FLOOR + 1) + " -5 " + (east - SIDE) + " "
            + (FLOOR + 5) + " -1 minecraft:stone");
        world.getServer().runCommand("tp @a " + HIGH_EYE.x + " " + (HIGH_EYE.y - 1.62) + " " + HIGH_EYE.z);
        context.waitFor(client -> client.player.getEyePosition().distanceTo(HIGH_EYE) < 1e-3);
        world.getServer().runCommand("time set noon");
        Worlds.waitForChunks(world);
        context.waitTicks(20);

        double surface = FLOOR + 4.9;
        List<Vec3> points = IntStream.of(-1, 1)
            .boxed()
            .flatMap(side -> IntStream.of(2, 3, 4).boxed().flatMap(off -> IntStream.of(-3, -1, 1, 3)
                .mapToObj(along -> new Vec3(POOL_X + 0.5 + along, surface, HIGH_EYE.z + side * off))))
            .toList();
        int[] pixels = shaders.pixelsAt(new Vec3(POOL_X + 0.5, surface, HIGH_EYE.z), points);
        int half = pixels.length / 2;
        double overStone = IntStream.of(pixels).limit(half).mapToDouble(VibrantShaders::luminance).average()
            .orElseThrow();
        double overAir = IntStream.of(pixels).skip(half).mapToDouble(VibrantShaders::luminance).average()
            .orElseThrow();
        Assert.that(Math.abs(overStone - overAir) <= ALIKE,
            () -> "the half of a pool out past the blocks WaterLight holds whose place a side nearer is stone is "
                + overStone + " bright and the half where it is air " + overAir + ".");
    }

    /** The view turned toward the hole is brighter than the same view turned the other way. */
    private static void compare(ClientGameTestContext context, TestSingleplayerContext world, String how) {
        int lit = centre(context, world, new Vec3(EYE.x + 2, EYE.y, EYE.z + 3));
        int roofed = centre(context, world, new Vec3(EYE.x - 2, EYE.y, EYE.z + 3));
        Assert.that(VibrantShaders.luminance(lit) > VibrantShaders.luminance(roofed) + BRIGHTER,
            () -> how + " the water seen under the hole in the roof is " + Integer.toHexString(lit & 0xFFFFFF)
                + " and the same view turned under the roof " + Integer.toHexString(roofed & 0xFFFFFF) + ".");
    }

    private static int centre(ClientGameTestContext context, TestSingleplayerContext world, Vec3 toward) {
        Stage.lookAt(context, toward);
        world.getServer().runCommand("time set noon");
        context.waitTicks(5);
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
