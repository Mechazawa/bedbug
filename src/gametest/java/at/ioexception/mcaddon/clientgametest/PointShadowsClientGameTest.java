package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.BlockLightQuality;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Under Block Light Quality Point Lights+ a block Java draws opaque shades a surface from a point light
 * behind it.
 *
 * The player stands in a closed room of white concrete with a torch on its floor and a block of
 * concrete one block east and one block south of the torch. Two points of the east wall lie
 * mirrored about the torch: the straight line from the torch to the southern point crosses the
 * block, the line to the northern point crosses nothing. Java's block light reaches both alike,
 * because the block lengthens no shortest way round it, so under Point Lights the two read the same,
 * and under Point Lights+ the southern point loses the torch's point light and reads darker. The floor
 * inside the torch's own block has nothing between it and the torch, so it keeps the same share of the
 * lit wall's brightness under both.
 */
public final class PointShadowsClientGameTest implements FabricClientGameTest {
    /** The shaded point against the lit one under Point Lights, which shades nothing: about 1.02. */
    private static final double ALIKE = 0.95;
    /**
     * The shaded point against the lit one under Point Lights+. The torch's point light is about a
     * third of the wall's light there, and the exposure compresses what is left, so about 0.81.
     */
    private static final double SHADED = 0.9;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            VibrantShaders.steadyLight = true;
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));

            int floor = Stage.FLOOR + 1;
            world.getServer().runCommand("fill -4 " + floor + " -4 4 " + (floor + 6) + " 4"
                + " minecraft:white_concrete hollow");
            world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:torch");
            world.getServer().runCommand("setblock 1 " + (floor + 1) + " 1 minecraft:white_concrete");
            // The player stands a block up, so the view to the shaded point passes over the block.
            world.getServer().runCommand("setblock -3 " + (floor + 1) + " -2 minecraft:white_concrete");
            world.getServer().runCommand("tp @a -2.5 " + (floor + 2) + " -1.5");
            context.waitFor(client -> client.player.getX() == -2.5);
            Worlds.waitForChunks(world);
            Vec3 shaded = new Vec3(3.99, floor + 1.5, 2.5);
            Vec3 lit = new Vec3(3.99, floor + 1.5, -1.5);
            Vec3 underTorch = new Vec3(0.15, floor + 1.0, 0.15);
            List<Vec3> points = List.of(shaded, lit, underTorch);
            Vec3 between = new Vec3(3.99, floor + 1.5, 0.5);

            context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.POINT_LIGHTS));
            int[] plain = shaders.pixelsAt(between, points);
            context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.POINT_SHADOWS));
            int[] shadowed = shaders.pixelsAt(between, points);
            context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.STANDARD));
            world.getServer().runCommand("fill -4 " + floor + " -4 4 " + (floor + 6) + " 4 minecraft:air");
            context.runOnClient(client -> PlatformRender.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");

            double plainShare = share(plain);
            Assert.that(plainShare >= ALIKE, () -> "under Point Lights the wall behind the block keeps " + plainShare
                + " of the brightness of the wall beside it (" + hex(plain) + ").");
            double shadowedShare = share(shadowed);
            Assert.that(shadowedShare <= SHADED, () -> "under Point Lights+ the wall behind the block keeps "
                + shadowedShare + " of the brightness of the wall beside it (" + hex(shadowed) + ").");
            double underShare = luminance(shadowed, 2) / Math.max(luminance(plain, 2), 1e-3);
            Assert.that(underShare >= ALIKE, () -> "under Point Lights+ the floor in the torch's own block keeps "
                + underShare + " of its share of the lit wall under Point Lights ("
                + Integer.toHexString(shadowed[2] & 0xFFFFFF) + " against " + Integer.toHexString(plain[2] & 0xFFFFFF)
                + ").");
        }
    }

    private static double share(int[] pixels) {
        return VibrantShaders.luminance(pixels[0]) / Math.max(VibrantShaders.luminance(pixels[1]), 1e-3);
    }

    /** The point's brightness over the lit wall's. */
    private static double luminance(int[] pixels, int point) {
        return VibrantShaders.luminance(pixels[point]) / Math.max(VibrantShaders.luminance(pixels[1]), 1e-3);
    }

    private static String hex(int[] pixels) {
        return Integer.toHexString(pixels[0] & 0xFFFFFF) + " against " + Integer.toHexString(pixels[1] & 0xFFFFFF);
    }
}
