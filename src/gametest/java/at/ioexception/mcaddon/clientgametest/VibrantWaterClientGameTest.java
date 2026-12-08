package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.function.IntSupplier;
import java.util.stream.IntStream;

/**
 * Bedbug Vibrant draws the test pack's water, `minecraft:default_water`, with its waves and caustics.
 *
 * The clock stands still. Seen at a low angle over a pool with a black floor, the surface is all
 * reflection and water, and its waves make it shimmer, where Bedbug Vibrant draws no texture of the
 * water. Seen from under the water of a pool with a white floor, with Sun Shadows on so the floor is
 * lit the way Bedrock lights it, the caustics play over the floor. Bedbug Vibrant draws no Java
 * water fog there, whose clearing as the eyes get used to the water would move the picture too.
 */
public final class VibrantWaterClientGameTest implements FabricClientGameTest {
    private static final int FRAMES = 8;
    private static final int TICKS_APART = 3;
    /**
     * How far the brightest and the darkest of the frames lie apart, in steps of eight bits. The
     * caustics move the floor by seven and the waves the surface by eight.
     */
    private static final int MOVING = 4;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("fillbiome -12 100 -12 12 136 12 minecraft:plains");
            int floor = Stage.FLOOR;
            world.getServer().runCommand("fill -4 " + (floor - 4) + " 2 4 " + floor + " 10 minecraft:black_concrete");
            world.getServer().runCommand("fill -3 " + (floor - 3) + " 3 3 " + floor + " 9 minecraft:water");
            world.getServer().runCommand("fill -4 " + (floor - 4) + " -10 4 " + floor + " -2 minecraft:white_concrete");
            world.getServer().runCommand("fill -3 " + (floor - 3) + " -9 3 " + floor + " -3 minecraft:water");
            context.runOnClient(client -> Platform.hideHud(client, true));
            Worlds.waitForChunks(world);

            Vec3 surface = new Vec3(0.5, floor + 0.9, 7.5);
            int waved = spread(context, () -> shaders.pixelAt(surface));

            world.getServer().runCommand("tp @a 0.5 " + (floor - 2) + " -5.5");
            context.waitFor(client -> client.player.getZ() == -5.5);
            context.runOnClient(client -> VibrantVisuals.SUN_SHADOWS.option.set(true));
            Vec3 bottom = new Vec3(2.5, floor - 3, -4.5);
            int playing = spread(context, () -> shaders.pixelAt(bottom));

            context.runOnClient(client -> {
                VibrantVisuals.SUN_SHADOWS.option.set(false);
                VibrantVisuals.WATER.option.set(false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            Assert.that(waved >= MOVING, () -> "with Water on the surface of a pool changes by only " + waved
                + " over time, though the water's waves move.");
            Assert.that(playing >= MOVING, () -> "with Water on the floor under water changes by only " + playing
                + " over time, though the water's caustics play on it.");
        }
    }

    /** How far apart the brightest and the darkest of a few frames are, with Water on. */
    private static int spread(ClientGameTestContext context, IntSupplier pixel) {
        context.runOnClient(client -> VibrantVisuals.WATER.option.set(true));
        context.waitTicks(2);
        int[] seen = IntStream.range(0, FRAMES).map(frame -> {
            context.waitTicks(TICKS_APART);
            return (int) Math.round(VibrantShaders.luminance(pixel.getAsInt()));
        }).toArray();
        return IntStream.of(seen).max().orElseThrow() - IntStream.of(seen).min().orElseThrow();
    }
}
