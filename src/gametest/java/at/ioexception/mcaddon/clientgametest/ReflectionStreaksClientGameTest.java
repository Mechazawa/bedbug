package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import java.util.List;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * A mirror's screen space reflection of a canopy of leaves over it is broken into no single rows.
 *
 * A floor of `tp:mirror`, a smooth metal, lies under a canopy of oak leaves two blocks thick, whose
 * underside stands a little over the eyes, so the frame shows the underside edge on and the mirror shows
 * it whole. The march breaks the reflection into rows: a ray that passes through a clear texel of the
 * underside goes out of view behind the texel beside it, and is lost, or was found on a face further up
 * the screen. Bedrock's gap fill closes a miss between two hits of the rows above and below, so the
 * reflection shows the canopy's leaves, with the sky through their clear texels, and no bright row one
 * pixel tall.
 */
public final class ReflectionStreaksClientGameTest implements FabricClientGameTest {
    /** A pixel of the underside's image this many times brighter than their median shows something else. */
    private static final double BRIGHTER = 1.6;

    /**
     * The share of the underside's image that may be bright pixels whose rows above and below are not.
     * Without the gap fill about 0.007 are, and with it under 0.001.
     */
    private static final double SINGLE_ROWS = 0.0025;

    /** The canopy's image is at most this share of the open sky's brightness beside it. */
    private static final double CANOPY = 0.7;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set 6000");
            int floor = Stage.FLOOR;
            world.getServer().runCommand("fill -12 " + (floor - 1) + " -4 12 " + (floor - 1) + " 30 minecraft:stone");
            world.getServer().runCommand("fill -12 " + floor + " -4 12 " + (floor + 14) + " 30 minecraft:air");
            world.getServer().runCommand("fill -12 " + floor + " -4 12 " + floor + " 30 tp:mirror");
            world.getServer().runCommand("fill -4 " + (floor + 4) + " 4 4 " + (floor + 5) + " 12 "
                + "minecraft:oak_leaves[persistent=true]");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, true);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
                Reflections.OPTION.set(Reflections.ULTRA);
                PlatformRender.hideHud(client, true);
            });
            world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 0.5 0 0");
            context.waitFor(client -> client.player.getY() == floor + 1);
            Worlds.waitForChunks(world);
            context.waitTicks(20);

            // The underside's image in the mirror, from a block inside its near edge to a block inside its
            // far edge, across the narrower of the two.
            double image = 2 * (floor + 1) - (floor + 4) - 0.01;
            int width = context.computeOnClient(client -> client.getWindow().getWidth());
            int height = context.computeOnClient(client -> client.getWindow().getHeight());
            List<int[]> corners = shaders.placesOf(List.of(new Vec3(-3, image, 7), new Vec3(4, image, 7),
                new Vec3(-3, image, 11), new Vec3(4, image, 11), new Vec3(-8, image, 9)), width, height);
            int[] frame = shaders.frame();

            context.runOnClient(client -> {
                Reflections.OPTION.set(Reflections.OFF);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                VibrantParts.set(VibrantVisuals.PBR, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            int top = Math.max(corners.get(2)[1], corners.get(3)[1]);
            int bottom = Math.min(Math.min(corners.get(0)[1], corners.get(1)[1]), height - 2);
            int left = Math.max(Math.min(corners.get(2)[0], corners.get(3)[0]), 1);
            int right = Math.min(Math.max(corners.get(2)[0], corners.get(3)[0]), width - 2);
            double[] read = IntStream.rangeClosed(top, bottom)
                .flatMap(y -> IntStream.rangeClosed(left, right).map(x -> y * width + x))
                .mapToDouble(index -> VibrantShaders.luminance(frame[index])).sorted().toArray();
            double median = read[read.length / 2];
            // The mirror beside the canopy's image reflects the open sky alone.
            int[] open = corners.get(4);
            double[] sky = IntStream.rangeClosed(-2, 2).flatMap(down -> IntStream.rangeClosed(-2, 2)
                .map(across -> (open[1] + down) * width + open[0] + across))
                .mapToDouble(index -> VibrantShaders.luminance(frame[index])).sorted().toArray();
            double skyMedian = sky[sky.length / 2];
            Assert.that(median < skyMedian * CANOPY, () -> "under Screen space the mirror's image of a canopy's"
                + " underside has a median of " + median + " against " + skyMedian + " where the mirror reflects the"
                + " open sky beside it, so the march did not find the canopy.");
            double bright = median * BRIGHTER;
            long single = IntStream.rangeClosed(top, bottom).mapToLong(y -> IntStream.rangeClosed(left, right)
                .filter(x -> VibrantShaders.luminance(frame[y * width + x]) > bright
                    && VibrantShaders.luminance(frame[(y - 1) * width + x]) <= bright
                    && VibrantShaders.luminance(frame[(y + 1) * width + x]) <= bright)
                .count()).sum();
            double share = single / (double) read.length;
            Assert.that(share <= SINGLE_ROWS, () -> "under Screen space " + share + " of the mirror's image of a"
                + " canopy's underside (rows " + top + " to " + bottom + ", columns " + left + " to " + right
                + ") is a bright pixel one row tall, over " + BRIGHTER + " times the image's median of " + median
                + ".");
        }
    }
}
