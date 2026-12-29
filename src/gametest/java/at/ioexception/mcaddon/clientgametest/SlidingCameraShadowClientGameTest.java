package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.ShadowTexels;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The sun's shadow of a still caster holds still while the camera moves.
 *
 * Eight short rows of slabs along z stand over a floor of white concrete, each at a height of its
 * own, so the edges of their shadows lie at sixteen different places within a shadow cell (blocky
 * shadows at four cells a block). A spectator about twenty blocks away slides along x 0.13 blocks at
 * a time, the view kept on the shadows, and at every step the middle of each cell round the shadows
 * is read from the frame the grade is handed and told lit or shaded against the sunlit cells of that
 * frame. No cell may change between steps. The slide crosses lines of Iris's two block grid, where
 * the shadow projection moves; a map whose texels move by other than whole texels of their own there
 * moves an edge across the middle of a cell beside it.
 */
public final class SlidingCameraShadowClientGameTest implements FabricClientGameTest {
    private static final int STEPS = 60;
    private static final double STEP = 0.13;
    /** The shadow cells a block across, Blocky Shadow Detail's least. */
    private static final int CELLS = 4;
    /** How far the camera stands south of the rows of slabs, and how high over the floor. */
    private static final double CAMERA_SOUTH = 22;
    private static final double CAMERA_HIGH = 6;
    /** The rows of slabs, each two blocks along z, at the heights from the lowest up. */
    private static final int SLAB_ROWS = 8;
    private static final int LOWEST = 4;
    /** The clock that puts the sun about 30 degrees from the zenith. */
    private static final int MORNING = 4000;
    /** A shaded cell keeps Bedrock's sky ambient, about a quarter of a sunlit one. */
    private static final double SHADED = 0.6;
    private static final int LIT_CELL = 0;
    private static final int SHADED_CELL = 1;
    private static final int UNREAD = -1;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set " + MORNING);
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
                ShadowTexels.OPTION.set(ShadowTexels.FOUR);
                ShadowTexels.OVERRIDE.set(true);
            });
            context.waitTicks(5);
            // The shadow of a point h over the floor falls h * slope further along x.
            double slope = Math.tan(Math.toRadians(context.computeOnClient(client -> CameraSkyLight.sunAngle())));
            int ground = Stage.FLOOR + 1;
            world.getServer().runCommand("fill -24 " + Stage.FLOOR + " -10 24 " + Stage.FLOOR
                + " 10 minecraft:white_concrete");
            List<Vec3> points = new ArrayList<>();
            double low = Double.MAX_VALUE;
            double high = -Double.MAX_VALUE;
            for (int row = 0; row < SLAB_ROWS; row++) {
                int height = LOWEST + row;
                int south = -SLAB_ROWS + 2 * row;
                int top = ground + height;
                world.getServer().runCommand("fill 0 " + top + " " + south + " 0 " + top + " " + (south + 1)
                    + " minecraft:smooth_stone_slab[type=bottom]");
                double from = Math.min(height * slope, (height + 0.5) * slope);
                double to = 1 + Math.max(height * slope, (height + 0.5) * slope);
                low = Math.min(low, from);
                high = Math.max(high, to);
                for (double x = Math.floor(from * CELLS) / CELLS - 0.5; x < to + 0.5; x += 1.0 / CELLS) {
                    // The cells along z away from the row's ends, where only the row's long edges reach.
                    for (int cell = 1; cell < 2 * CELLS - 1; cell++) {
                        points.add(new Vec3(x + 0.5 / CELLS, ground, south + (cell + 0.5) / CELLS));
                    }
                }
            }
            Worlds.waitForChunks(world);
            Vec3 aim = new Vec3((low + high) / 2, ground, 0);
            // The camera stands on the side of the shadows away from the slabs, so no slab hides a cell.
            double side = Math.signum(slope);
            double startX = side > 0 ? high + 4 : low - 4;

            List<int[]> steps = new ArrayList<>();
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
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("fill -24 " + Stage.FLOOR + " -10 24 " + (ground + LOWEST + SLAB_ROWS)
                + " 10 minecraft:air");
            world.getServer().runCommand("gamerule advance_time true");

            int[] first = steps.getFirst();
            long shadedCells = IntStream.of(first).filter(read -> read == SHADED_CELL).count();
            long litCells = IntStream.of(first).filter(read -> read == LIT_CELL).count();
            Assert.that(shadedCells >= SLAB_ROWS && litCells >= SLAB_ROWS
                && shadedCells + litCells >= 0.9 * first.length,
                () -> shadedCells + " shaded and " + litCells + " lit of " + first.length
                    + " cells round the shadows of rows of slabs.");
            List<String> changes = new ArrayList<>();
            for (int step = 1; step < STEPS; step++) {
                int[] before = steps.get(step - 1);
                int[] after = steps.get(step);
                int changed = (int) IntStream.range(0, after.length).filter(index -> before[index] != UNREAD
                    && after[index] != UNREAD && before[index] != after[index]).count();
                if (changed > 0) {
                    changes.add(String.format(Locale.ROOT, "%d at x = %.2f", changed, startX + side * step * STEP));
                }
            }
            Assert.that(changes.isEmpty(), () -> "the cells round still shadows changed between steps of a camera"
                + " sliding " + STEP + " blocks at a time: " + String.join(", ", changes) + ".");
        }
    }

    /**
     * Whether each cell reads as shaded in the next frame, against the brightest point read. A cell is
     * read at its middle and a fifth of a block toward each of its four sides; where the five disagree,
     * a pixel has fallen on the cell beside it and the cell is not read in that frame.
     */
    private static int[] shaded(ClientGameTestContext context, VibrantShaders shaders, List<Vec3> points) {
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        double inside = 0.4 / CELLS;
        List<Vec3> offsets = List.of(Vec3.ZERO, new Vec3(inside, 0, 0), new Vec3(-inside, 0, 0),
            new Vec3(0, 0, inside), new Vec3(0, 0, -inside));
        double[][] light = points.stream().map(point -> offsets.stream().mapToDouble(offset -> {
            Vec3 at = point.add(offset);
            int[] pixel = shaders.placeOf(at, frame.width(), frame.height());
            Assert.that(pixel[0] >= 0 && pixel[0] < frame.width() && pixel[1] >= 0 && pixel[1] < frame.height(),
                () -> "the frame does not show " + at + ".");
            float[] scene = frame.sceneAt(pixel[0], pixel[1]);
            return 0.2126 * scene[0] + 0.7152 * scene[1] + 0.0722 * scene[2];
        }).toArray()).toArray(double[][]::new);
        double sunlit = Stream.of(light).flatMapToDouble(DoubleStream::of).max().orElse(0);
        return Stream.of(light).mapToInt(reads -> {
            long shadedReads = DoubleStream.of(reads).filter(read -> read < SHADED * sunlit).count();
            if (shadedReads == reads.length) return SHADED_CELL;
            return shadedReads == 0 ? LIT_CELL : UNREAD;
        }).toArray();
    }
}
