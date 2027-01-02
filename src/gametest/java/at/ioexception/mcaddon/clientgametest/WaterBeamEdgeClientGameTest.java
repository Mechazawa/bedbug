package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;

/**
 * The edge of a beam of sunlight in the water the camera is in runs straight. Bedbug Vibrant keeps the
 * water's volume per froxel, a tile of eight by eight pixels by a depth slice, and a pixel mixes the
 * tiles round it. A tile marched along its middle ray alone had the beam's edge in or out by whole
 * steps from one tile to the next, and the mix drew it as a row of lumps the size of a tile.
 *
 * A spectator floats in a flooded stone room at noon with Sun Shadows on. The room is warm ocean, whose
 * water the test pack makes pure (`tp:clear_water`), and the pushed `tp:abyss` fog colours the water's
 * ambient light near black, so the sun scattered in a sheet under a slit across the roof stands out.
 * The spectator looks up toward the slit, where the sun scatters forward, and the sheet's west side
 * stands left of the middle of the view. Along every row of the lower part of the frame the edge is
 * where the brightness first reaches a level between the water beside the sheet and the sheet. A plane
 * seen from a point projects to a line, so those places lie on one, and the rows may stray from the
 * line fitted through them by little more than a pixel.
 */
public final class WaterBeamEdgeClientGameTest implements FabricClientGameTest {
    private static final int FLOOR = Stage.FLOOR;
    private static final Vec3 EYE = new Vec3(0.5, FLOOR + 6.6, 0.5);
    /** The slit's west end, its z and its east end. */
    private static final int SLIT_WEST = 2;
    private static final int SLIT_Z = 5;
    private static final int SLIT_EAST = 13;
    /** The share of the frame's height read, from its foot. */
    private static final double ROWS = 0.4;
    /** The least brightness from the water beside the sheet to the sheet, in steps of eight bits. */
    private static final double CONTRAST = 12;
    /**
     * How far the edge may stray from its line, in pixels (Edge). Tiles marched along their middle ray
     * alone strayed 1.5, tiles taking the mean of four marches 0.75.
     */
    private static final double STRAY = 1.1;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("fillbiome -20 100 -20 20 150 40 minecraft:warm_ocean");
            world.getServer().runCommand("fill -16 " + FLOOR + " -2 16 " + (FLOOR + 14) + " 31 minecraft:stone");
            world.getServer().runCommand("fill -15 " + (FLOOR + 1) + " -1 15 " + (FLOOR + 13) + " 30 minecraft:water");
            world.getServer().runCommand("fill " + SLIT_WEST + " " + (FLOOR + 14) + " " + SLIT_Z + " " + SLIT_EAST
                + " " + (FLOOR + 14) + " " + SLIT_Z + " minecraft:air");
            world.getServer().runCommand("bedrock fog @a push tp:abyss abyss");
            world.getServer().runCommand("tp @a " + EYE.x + " " + (EYE.y - 1.62) + " " + EYE.z);
            context.waitFor(client -> client.player.getEyePosition().distanceTo(EYE) < 1e-3);
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.WATER, true);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
            });
            Worlds.waitForChunks(world);
            Stage.lookAt(context, new Vec3(EYE.x, EYE.y + 6, EYE.z + 6));
            context.waitTicks(20);
            VibrantShaders.waitForUnderwaterSky(context);
            context.waitTicks(10);

            int width = context.computeOnClient(client -> PlatformRender.mainRenderTarget(client).width);
            int[] frame = shaders.frame();
            Edge edge = Edge.of(frame, width);
            Assert.that(edge.contrast() >= CONTRAST, () -> "the sheet of sunlight in the water is only "
                + edge.contrast() + " brighter than the water beside it.");
            // 26.1.2 hands the grade an eight bit frame, whose steps in this dark water the exposure lifts
            // into plateaus, so each row's edge is read to half a pixel at best.
            Assert.that(!VibrantShaders.SCENE_LIGHT_PAST_ONE || edge.stray() <= STRAY,
                () -> "the sheet's edge strays " + edge.stray() + " pixels from a straight line across "
                    + edge.rows() + " rows: " + edge.places());

            world.getServer().runCommand("bedrock fog @a pop abyss");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                VibrantParts.set(VibrantVisuals.WATER, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    /**
     * Where the sheet's left edge crosses each row read, at a quarter, a half and three quarters of the
     * way from the water beside the sheet to the sheet, and how far the rows stray from the line fitted
     * through each: the mean over the three of the 90th percentile, which passes over a mote.
     */
    private record Edge(double contrast, double stray, int rows, String places) {
        private static final double[] LEVELS = {0.25, 0.5, 0.75};

        static Edge of(int[] frame, int width) {
            int height = frame.length / width;
            // Facing south, the sheet lies to the left of the middle.
            int from = width / 2;
            int to = width / 20;
            List<double[]> profiles = IntStream.range((int) (height * (1 - ROWS)), height)
                .mapToObj(y -> IntStream.range(0, from - to)
                    .mapToDouble(x -> VibrantShaders.luminance(frame[y * width + from - x])).toArray())
                .toList();
            double contrast = profiles.stream()
                .mapToDouble(profile -> DoubleStream.of(profile).max().orElseThrow() - profile[0])
                .min().orElseThrow();
            List<List<double[]>> crossings = DoubleStream.of(LEVELS)
                .mapToObj(level -> crossings(profiles, from, (int) (height * (1 - ROWS)), level))
                .toList();
            double stray = crossings.stream().mapToDouble(Edge::stray).average().orElseThrow();
            List<double[]> half = crossings.get(1);
            String places = IntStream.iterate(0, index -> index < half.size(), index -> index + 8)
                .mapToObj(index -> String.format(" %.1f", half.get(index)[1]))
                .collect(Collectors.joining());
            return new Edge(contrast, stray, half.size(), places);
        }

        /** Where each row first reaches `level` of the way up its profile, as (y, x). */
        private static List<double[]> crossings(List<double[]> profiles, int from, int top, double level) {
            List<double[]> crossings = new ArrayList<>();
            for (int row = 0; row < profiles.size(); row++) {
                double[] profile = profiles.get(row);
                double target = profile[0] + (DoubleStream.of(profile).max().orElseThrow() - profile[0]) * level;
                for (int x = 1; x < profile.length; x++) {
                    if (profile[x] < target) continue;
                    double share = (target - profile[x - 1]) / Math.max(profile[x] - profile[x - 1], 1e-9);
                    crossings.add(new double[] {top + row, from - (x - 1 + share)});
                    break;
                }
            }
            return crossings;
        }

        /** The 90th percentile of how far `crossings` lie from the line fitted through them. */
        private static double stray(List<double[]> crossings) {
            double[] fit = line(crossings);
            double[] strays = crossings.stream()
                .mapToDouble(crossing -> Math.abs(crossing[1] - (fit[0] + fit[1] * crossing[0])))
                .sorted().toArray();
            return strays.length == 0 ? Double.MAX_VALUE : strays[(int) (strays.length * 0.9)];
        }

        /** The least squares line x = a + b y through `points` of (y, x). */
        private static double[] line(List<double[]> points) {
            double n = points.size();
            double sumY = points.stream().mapToDouble(point -> point[0]).sum();
            double sumX = points.stream().mapToDouble(point -> point[1]).sum();
            double sumYY = points.stream().mapToDouble(point -> point[0] * point[0]).sum();
            double sumYX = points.stream().mapToDouble(point -> point[0] * point[1]).sum();
            double slope = (n * sumYX - sumY * sumX) / Math.max(n * sumYY - sumY * sumY, 1e-9);
            return new double[] {(sumX - slope * sumY) / n, slope};
        }
    }
}
