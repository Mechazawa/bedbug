package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.stream.IntStream;

/**
 * Under Ray Traced a reflection fades into what Screen space shows as its ray nears the side of the
 * grid of blocks the trace walks, so a mirror whose reflected rays cross that side shows no edge.
 *
 * The player floats 16 blocks over a long floor of `tp:mirror` running east, under a strip of red
 * concrete 22 blocks over the floor that runs past the grid's east side, 64 blocks from the player.
 * The floor near the player reflects the strip well inside the grid, and the floor further east
 * reflects it past the grid's side, where the trace finds nothing and Screen space cannot see the
 * strip out of view. The floor is read along the line under the player's view at a sixteenth of a
 * block: its near end is redder than its far end, and no two neighbouring points differ by more than
 * {@link #STEP} in any channel.
 */
public final class RayTracedEdgeClientGameTest implements FabricClientGameTest {
    /** How far under the stage's floor the mirror floor lies. */
    private static final int MIRROR_DEPTH = 14;
    /** How far over the mirror floor the red strip lies. */
    private static final int STRIP_HEIGHT = 22;
    /** The east end of the strip, past the grid's side 64 blocks east of the player. */
    private static final int STRIP_END = 76;
    /** The stretch of floor read, from the west, reflecting the strip from 34 to 72 blocks east. */
    private static final double NEAR = 14;
    private static final double FAR = 30;
    /** Points read a block. */
    private static final int PER_BLOCK = 16;
    /** How much redder than blue the near floor turns over the far floor, in steps of eight bits. */
    private static final int CONTRAST = 20;
    /** The most two neighbouring points of the floor may differ in a channel, in steps of eight bits. */
    private static final int STEP = 6;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            int floor = Stage.FLOOR;
            int mirror = floor - MIRROR_DEPTH;
            int strip = mirror + STRIP_HEIGHT;
            world.getServer().runCommand("fill -8 " + floor + " -8 8 " + floor + " 8 minecraft:air");
            world.getServer().runCommand("fill 8 " + mirror + " -3 40 " + mirror + " 3 tp:mirror");
            world.getServer().runCommand("fill 20 " + strip + " -2 " + STRIP_END + " " + strip
                + " 2 minecraft:red_concrete");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, true);
                Reflections.OPTION.set(Reflections.RAY_TRACED);
                PlatformRender.hideHud(client, true);
            });
            Worlds.waitForChunks(world);
            context.waitTicks(10);

            List<Vec3> points = IntStream.rangeClosed(0, (int) ((FAR - NEAR) * PER_BLOCK))
                .mapToObj(index -> new Vec3(NEAR + (double) index / PER_BLOCK, mirror + 1, 0.5)).toList();
            int[] read = shaders.pixelsAt(new Vec3((NEAR + FAR) / 2, mirror + 1, 0.5), points);

            context.runOnClient(client -> {
                Reflections.OPTION.set(Reflections.ULTRA);
                VibrantParts.set(VibrantVisuals.PBR, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            int contrast = redderThanBlue(read[0]) - redderThanBlue(read[read.length - 1]);
            int at = IntStream.range(1, read.length).boxed()
                .max((left, right) -> Integer.compare(jumpAt(read, left), jumpAt(read, right))).orElse(1);
            int jump = jumpAt(read, at);
            Assert.that(contrast >= CONTRAST, () -> "under Ray traced the mirror reflecting a red strip inside the"
                + " grid is " + Integer.toHexString(read[0] & 0xFFFFFF) + " and past its side " + Integer.toHexString(
                read[read.length - 1] & 0xFFFFFF) + ", " + contrast + " redder than blue.");
            Assert.that(jump <= STEP, () -> "under Ray traced the mirror jumps by " + jump + " between "
                + Integer.toHexString(read[at - 1] & 0xFFFFFF) + " and " + Integer.toHexString(read[at] & 0xFFFFFF)
                + " at " + points.get(at) + ", where its reflected rays cross the side of the traced grid.");
        }
    }

    private static int redderThanBlue(int pixel) {
        return (pixel >> 16 & 0xFF) - (pixel & 0xFF);
    }

    /** The most a channel of point `index` differs from the point before it, in steps of eight bits. */
    private static int jumpAt(int[] read, int index) {
        return IntStream.of(16, 8, 0)
            .map(shift -> Math.abs((read[index] >> shift & 0xFF) - (read[index - 1] >> shift & 0xFF)))
            .max().orElse(0);
    }
}
