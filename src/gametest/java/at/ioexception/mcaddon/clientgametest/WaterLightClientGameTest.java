package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.WaterLight;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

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
 * shadow map decides. Each view is the median of a square in the middle of the frame, since a mote
 * drifting in the water may cover the middle pixel.
 *
 * Then a pool in the open, out past the blocks `WaterLight` holds around the camera, is seen from high
 * above the stage at noon with Sun Shadows off and the waves held still. The image holds each block at
 * its place modulo its side, so the block a side nearer the camera stands where the pool would be read.
 * That block is air and then stone, and the pool, open to the sky either way, has to be drawn alike.
 *
 * Last, a deep pool is covered and the sky light the image holds at its foot has to fall to nothing.
 */
public final class WaterLightClientGameTest implements FabricClientGameTest {
    /** In steps of eight bits of luminance. */
    private static final double BRIGHTER = 10;
    /** The side of the square a view is read over, in pixels, wider than twice a mote's. */
    private static final int READ_SIDE = 41;
    private static final int FLOOR = Stage.FLOOR;
    /** The top block of a section, and of the covered pool's water. */
    private static final int SURFACE = 143;
    private static final Vec3 EYE = new Vec3(0.5, FLOOR + 5.6, 0.5);
    /** `WaterLight`'s side, in blocks. */
    private static final int SIDE = 80;
    /** The pool's middle across, past the blocks the image holds around a camera over the stage. */
    private static final int POOL_X = 56;
    private static final Vec3 HIGH_EYE = new Vec3(0.5, FLOOR + 30.6, 0.5);
    /** In steps of eight bits of luminance. */
    private static final double ALIKE = 2;
    /** The moment the waves are held at while the pool is read, in seconds. */
    private static final float PINNED_SECONDS = 10;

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
                PlatformRender.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.WATER, true);
            });
            Worlds.waitForChunks(world);
            context.waitTicks(20);

            compare(context, world, shaders, "with Bedbug Vibrant and no shadow map");
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
            context.waitTicks(20);
            compare(context, world, shaders, "with Bedbug Vibrant and Sun Shadows");
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
            farPool(context, world, shaders);
            coveredPool(context, world);
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.WATER, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    /** A pool past the image's blocks, read before and after the block a side nearer turns to stone. */
    private static void farPool(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        int west = POOL_X - 4;
        int east = POOL_X + 4;
        world.getServer().runCommand("fillbiome " + (west - 1) + " 100 -6 " + (east + 1) + " 150 6 minecraft:plains");
        world.getServer().runCommand("fill " + (west - 1) + " " + FLOOR + " -6 " + (east + 1) + " " + (FLOOR + 4)
            + " 6 minecraft:stone");
        world.getServer().runCommand("fill " + west + " " + (FLOOR + 1) + " -5 " + east + " " + (FLOOR + 4)
            + " 5 minecraft:water");
        world.getServer().runCommand("tp @a " + HIGH_EYE.x + " " + (HIGH_EYE.y - 1.62) + " " + HIGH_EYE.z);
        context.waitFor(client -> client.player.getEyePosition().distanceTo(HIGH_EYE) < 1e-3);
        world.getServer().runCommand("time set noon");
        Worlds.waitForChunks(world);
        context.waitTicks(20);

        double surface = FLOOR + 4.9;
        List<Vec3> points = IntStream.of(-4, -3, -2, -1).boxed()
            .flatMap(z -> IntStream.of(-3, -1, 1, 3)
                .mapToObj(along -> new Vec3(POOL_X + 0.5 + along, surface, z + 0.5)))
            .toList();
        Vec3 centre = new Vec3(POOL_X + 0.5, surface, -2);
        VibrantShaders.pinnedSeconds = PINNED_SECONDS;
        double openAir = brightness(shaders.pixelsAt(centre, points));
        world.getServer().runCommand("fill " + (west - SIDE) + " " + (FLOOR + 1) + " -5 " + (east - SIDE) + " "
            + (FLOOR + 5) + " -1 minecraft:stone");
        context.waitTicks(20);
        double stone = brightness(shaders.pixelsAt(centre, points));
        VibrantShaders.pinnedSeconds = Float.NaN;
        Assert.that(Math.abs(stone - openAir) <= ALIKE,
            () -> "a pool out past the blocks WaterLight holds is " + openAir + " bright while the block a side "
                + "nearer is air and " + stone + " once it is stone.");
    }

    /**
     * A pool 24 blocks deep whose surface is at the top of a section, covered a block above. The cover
     * is two sections over the pool's foot, and the foot's own light is nothing before and after, so
     * only the light change in the section between them says the foot has to be read again.
     */
    private static void coveredPool(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("tp @a " + EYE.x + " " + (EYE.y - 1.62) + " " + EYE.z);
        context.waitFor(client -> client.player.getEyePosition().distanceTo(EYE) < 1e-3);
        world.getServer().runCommand("fill 19 " + FLOOR + " -12 27 " + SURFACE + " -4 minecraft:stone");
        world.getServer().runCommand("fill 20 " + (FLOOR + 1) + " -11 26 " + SURFACE + " -5 minecraft:water");
        Worlds.waitForChunks(world);
        context.waitTicks(20);
        BlockPos foot = new BlockPos(23, FLOOR + 1, -8);
        int open = heldSkyLight(context, foot);
        Assert.that(open == 15, () -> "WaterLight holds sky light " + open + " at the foot of an open pool.");
        world.getServer().runCommand("fill 19 " + (SURFACE + 1) + " -12 27 " + (SURFACE + 1) + " -4 minecraft:stone");
        context.waitTicks(20);
        int covered = heldSkyLight(context, foot);
        Assert.that(covered == 0,
            () -> "WaterLight holds sky light " + covered + " at the foot of a pool under a cover.");
    }

    /** The sky light `WaterLight`'s image holds for a block. */
    private static int heldSkyLight(ClientGameTestContext context, BlockPos block) {
        return context.computeOnClient(client -> WaterLight.skyLight(block));
    }

    private static double brightness(int[] pixels) {
        return IntStream.of(pixels).mapToDouble(VibrantShaders::luminance).average().orElseThrow();
    }

    /**
     * The view turned toward the hole is brighter than the same view turned the other way. With Sun
     * Shadows the grade exposes each frame by its own average, which brings two views toward one
     * brightness, so both are read at the exposure held from before the first.
     */
    private static void compare(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, String how) {
        VibrantShaders.heldExposure = true;
        int lit = centre(context, world, shaders, new Vec3(EYE.x + 2, EYE.y, EYE.z + 3));
        int roofed = centre(context, world, shaders, new Vec3(EYE.x - 2, EYE.y, EYE.z + 3));
        VibrantShaders.heldExposure = false;
        Assert.that(VibrantShaders.luminance(lit) > VibrantShaders.luminance(roofed) + BRIGHTER,
            () -> how + " the water seen under the hole in the roof is " + Integer.toHexString(lit & 0xFFFFFF)
                + " and the same view turned under the roof " + Integer.toHexString(roofed & 0xFFFFFF) + ".");
    }

    private static int centre(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, Vec3 toward) {
        Stage.lookAt(context, toward);
        world.getServer().runCommand("time set noon");
        VibrantShaders.waitForUnderwaterSky(context);
        return IntStream.of(shaders.middle(READ_SIDE)).boxed()
            .sorted(Comparator.comparingDouble(VibrantShaders::luminance))
            .toList()
            .get(READ_SIDE * READ_SIDE / 2);
    }
}
