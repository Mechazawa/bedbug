package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.ShadowTexels;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * The sun's shadow of a still caster holds still while the camera moves.
 *
 * A row of slabs along z stands over a floor of white concrete, with the sun at a height that puts an
 * edge of the row's shadow just beside the middle of a shadow cell (blocky shadows at four cells a
 * block). A spectator about twenty blocks away slides along x a little at a time, the view kept on the
 * shadow, and at every step the middle of each cell round the shadow is read from the frame the grade
 * is handed and told lit or shaded against the sunlit cells of that frame. No cell may change between
 * steps. The slide crosses the lines of Iris's two block grid, where the shadow projection moves; a map
 * whose texels move by other than whole texels of their own there moves the shadow's edge across the
 * middles of the cells beside it.
 */
public final class SlidingCameraShadowClientGameTest implements FabricClientGameTest {
    private static final int STEPS = 60;
    private static final double STEP = 0.13;
    /** The shadow cells a block across, Shadow Texel Size's least. */
    private static final int CELLS = 4;
    /** How far the camera stands south of the row of slabs, and how high over the floor. */
    private static final double CAMERA_SOUTH = 22;
    private static final double CAMERA_HIGH = 6;
    /** The rows of cells read along z, either way from the middle of the row of slabs. */
    private static final int ROWS = 10;
    /** The range from a cell's middle that an edge has to lie in for the test to be worth running. */
    private static final double NEAREST_EDGE = 0.004;
    private static final double FARTHEST_EDGE = 0.025;
    /** A shaded cell keeps Bedrock's sky ambient, about a quarter of a sunlit one. */
    private static final double SHADED = 0.6;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            context.runOnClient(client -> {
                Platform.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
                ShadowTexels.OPTION.set(ShadowTexels.FOUR);
                ShadowTexels.OVERRIDE.set(true);
            });

            Setup setup = setUp(context, world);
            int ground = Stage.FLOOR + 1;
            List<Vec3> points = new ArrayList<>();
            for (int row = -ROWS; row < ROWS; row++) {
                for (double x = Math.floor(setup.low * CELLS) / CELLS - 1; x < setup.high + 1; x += 1.0 / CELLS) {
                    points.add(new Vec3(x + 0.5 / CELLS, ground, (row + 0.5) / CELLS));
                }
            }
            Vec3 aim = new Vec3((setup.low + setup.high) / 2, ground, 0);
            // The camera stands on the side of the shadow away from the slabs, so no slab hides a cell.
            double side = Math.signum(setup.slope);
            double startX = side > 0 ? setup.high + 4 : setup.low - 4;

            List<boolean[]> steps = new ArrayList<>();
            for (int step = 0; step < STEPS; step++) {
                double x = startX + side * step * STEP;
                world.getServer().runCommand(String.format(Locale.ROOT, "tp @a %.4f %.4f %.4f", x,
                    ground + CAMERA_HIGH, -CAMERA_SOUTH));
                context.waitFor(client -> Math.abs(client.player.getX() - x) < 1e-3);
                Stage.lookAt(context, aim);
                context.waitTicks(2);
                steps.add(shaded(context, shaders, points));
            }

            context.runOnClient(client -> {
                ShadowTexels.OVERRIDE.set(false);
                ShadowTexels.OPTION.set(ShadowTexels.SIXTEEN);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand(String.format(Locale.ROOT, "fill -16 %d -8 16 %d 8 minecraft:air",
                ground - 1, ground + setup.height + 1));
            world.getServer().runCommand("gamerule advance_time true");

            boolean[] first = steps.getFirst();
            long shadedCells = IntStream.range(0, first.length).filter(index -> first[index]).count();
            Assert.that(shadedCells >= ROWS && shadedCells <= first.length - ROWS, () -> shadedCells + " of "
                + first.length + " cells round the shadow of a row of slabs read as shaded.");
            List<String> changes = new ArrayList<>();
            for (int step = 1; step < STEPS; step++) {
                boolean[] before = steps.get(step - 1);
                boolean[] after = steps.get(step);
                int changed = (int) IntStream.range(0, after.length).filter(index -> before[index] != after[index]).count();
                if (changed > 0) {
                    changes.add(String.format(Locale.ROOT, "%d at x = %.2f", changed, startX + side * step * STEP));
                }
            }
            Assert.that(changes.isEmpty(), () -> "the cells round a still shadow changed between steps of a camera"
                + " sliding " + STEP + " blocks at a time: " + String.join(", ", changes) + ".");
        }
    }

    private record Setup(int height, double slope, double low, double high) {
    }

    /**
     * Sets a clock and a height of the row of slabs that put an edge of its shadow within a fortieth of
     * a block of a cell's middle, without touching it, and builds the row and the floor.
     */
    private static Setup setUp(ClientGameTestContext context, TestSingleplayerContext world) {
        for (int time = 2000; time <= 5000; time += 250) {
            world.getServer().runCommand("time set " + time);
            context.waitTicks(5);
            double slope = Math.tan(Math.toRadians(context.computeOnClient(client -> CameraSkyLight.sunAngle())));
            if (Math.abs(slope) < 0.2) continue;
            for (int height = 4; height <= 12; height++) {
                // The shadow of a point h over the floor falls h * slope further along x.
                double low = Math.min(height * slope, (height + 0.5) * slope);
                double high = 1 + Math.max(height * slope, (height + 0.5) * slope);
                if (nearMiddle(low) || nearMiddle(high)) {
                    int top = Stage.FLOOR + 1 + height;
                    world.getServer().runCommand("fill -16 " + Stage.FLOOR + " -8 16 " + Stage.FLOOR
                        + " 8 minecraft:white_concrete");
                    world.getServer().runCommand("fill 0 " + top + " -6 0 " + top
                        + " 6 minecraft:smooth_stone_slab[type=bottom]");
                    Worlds.waitForChunks(world);
                    return new Setup(height, slope, low, high);
                }
            }
        }
        throw new AssertionError("no clock from 2000 to 5000 and no height from 4 to 12 put an edge of the"
            + " shadow of a row of slabs near the middle of a shadow cell.");
    }

    private static boolean nearMiddle(double edge) {
        double fromMiddle = Math.abs((edge * CELLS - 0.5) - Math.round(edge * CELLS - 0.5)) / CELLS;
        return fromMiddle >= NEAREST_EDGE && fromMiddle <= FARTHEST_EDGE;
    }

    /** Whether the middle of each cell reads as shaded in the next frame, against the brightest of them. */
    private static boolean[] shaded(ClientGameTestContext context, VibrantShaders shaders, List<Vec3> points) {
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        double[] light = points.stream().mapToDouble(point -> {
            int[] at = shaders.placeOf(point, frame.width(), frame.height());
            Assert.that(at[0] >= 0 && at[0] < frame.width() && at[1] >= 0 && at[1] < frame.height(),
                () -> "the frame does not show " + point + ".");
            float[] scene = frame.sceneAt(at[0], at[1]);
            return 0.2126 * scene[0] + 0.7152 * scene[1] + 0.0722 * scene[2];
        }).toArray();
        double sunlit = IntStream.range(0, light.length).mapToDouble(index -> light[index]).max().orElse(0);
        boolean[] shaded = new boolean[light.length];
        for (int index = 0; index < light.length; index++) shaded[index] = light[index] < SHADED * sunlit;
        return shaded;
    }
}
