package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.CloudGrid;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.clientgametest.mixin.CloudRendererAccessor;
import at.ioexception.mcaddon.platform.PlatformRender;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Java's clouds are drawn on Bedrock's grid ({@link CloudGrid}) under Bedbug Vibrant and on Java's own
 * without it, and they shade the sun under the pack, as Bedrock's clouds do, down to 0.6 of it.
 *
 * The test first reads the cell `CloudRenderer` built its mesh round: without the pack the camera's
 * cell on Java's grid (12 blocks, rows 3.96 blocks off, a drift of 0.03 blocks a tick), with the pack
 * its cell on Bedrock's (16 blocks, rows from z 0, a drift of 0.02). At noon, with the clock stopped,
 * it works out from the cloud texture which ground the way to the sun leaves under a cloud cell of
 * Bedrock's grid and which it leaves in the open, and lays white concrete over two such points. Seen from above in the
 * scene light the colour grade reads, the ground under the cloud is darker than the ground beside it,
 * by the shade on its sunlight alone: its light is the sky ambient plus at least 0.6 of the sun. With
 * the clouds turned off the two points are lit alike. At midnight, with the moon the light, the two
 * points are lit alike under the clouds too: Bedrock's clouds cast no shadow while the sun is below
 * the horizon (read from the Bedrock client 1.26.65.1).
 */
public final class CloudShadowClientGameTest implements FabricClientGameTest {
    private static final Identifier CLOUDS = Identifier.withDefaultNamespace("textures/environment/clouds.png");
    private static final double JAVA_CELL = 12;
    private static final double JAVA_ROW_OFFSET = 3.96;
    private static final double JAVA_DRIFT = 0.03;
    /** Where the camera stands, along both X and Z, as the test reads which cell the clouds were built round. */
    private static final double GRID_PLACE = 100.5;
    private static final double CLOUD_THICKNESS = 4;
    /** The points stay this far from every cell's edge, past the width a cloud shadow's edge fades over. */
    private static final double MARGIN = 2.5;
    /** How far from the stage the search for a pair of points reaches. */
    private static final int SEARCH = 72;
    /**
     * The search runs round the middle of row 44 of the cloud texture, whose rows 42 to 45 hold a cloud
     * in about half their cells, where the rows round z 0 hold one in a tenth or less.
     */
    private static final int SEARCH_Z = 44 * 16 + 8;
    /** How high over the concrete the air is cleared, so no hill or tree shades it. */
    private static final int CLEARED = 60;
    /** The two points lie no further apart than this, so one frame from above shows both. */
    private static final int APART = 10;
    private static final int CAMERA_HEIGHT = 14;
    /** The share of its sunlight the shaded ground keeps at least, Bedrock's floor. */
    private static final double FLOOR_SHADE = 0.6;
    /** The shaded ground has to lose at least this share of the light the open ground has. */
    private static final double LEAST_LOSS = 0.05;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tick freeze");
            CloudStatus clouds = context.computeOnClient(client -> client.options.cloudStatus().get());
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                client.options.cloudStatus().set(CloudStatus.FANCY);
            });
            // Java's grid puts this place in row 8 and Bedrock's in row 6.
            world.getServer().runCommand("tp @a " + GRID_PLACE + " " + (Stage.FLOOR + CAMERA_HEIGHT) + " "
                + GRID_PLACE);
            context.waitFor(client -> Math.abs(client.player.getZ() - GRID_PLACE) < 1e-3);
            context.waitTicks(5);
            String javaGrid = context.computeOnClient(client -> gridMiss(client, JAVA_CELL, JAVA_ROW_OFFSET,
                JAVA_DRIFT));
            try (VibrantShaders shaders = VibrantShaders.choose(context)) {
                context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
                context.waitTicks(5);
                String bedrockGrid = context.computeOnClient(client -> gridMiss(client, CloudGrid.CELL, 0,
                    CloudGrid.DRIFT_PER_TICK));
                Assert.that(bedrockGrid == null, () -> "under Bedbug Vibrant " + bedrockGrid);
                shade(context, world, shaders);
            } finally {
                context.runOnClient(client -> {
                    VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                    client.options.cloudStatus().set(clouds);
                    PlatformRender.hideHud(client, false);
                });
                world.getServer().runCommand("tick unfreeze");
                world.getServer().runCommand("gamerule advance_time true");
            }
            Assert.that(javaGrid == null, () -> "without Bedbug Vibrant " + javaGrid);
        }
    }

    /**
     * Null where the cell `CloudRenderer` built its last mesh round is the one the camera stands in on
     * a grid of `cell` blocks, rows `rowOffset` blocks off and a drift of `drift` blocks a tick toward
     * -x, at the game time or a tick on; otherwise what it found.
     */
    private static String gridMiss(Minecraft client, double cell, double rowOffset, double drift) {
        //? if >=26.2 {
        CloudRendererAccessor renderer = (CloudRendererAccessor) client.levelRenderer.cloudRenderer();
        //?} else {
        /*CloudRendererAccessor renderer = (CloudRendererAccessor) client.levelRenderer.getCloudRenderer();
        *///?}
        Vec3 camera = PlatformRender.cameraPosition();
        long ticks = client.level.getGameTime();
        int width = 256;
        int row = Math.floorMod((int) Math.floor((camera.z + rowOffset) / cell), width);
        boolean columnFound = false;
        for (long tick = ticks; tick <= ticks + 1; tick++) {
            columnFound |= Math.floorMod((int) Math.floor((camera.x + tick * drift) / cell), width)
                == renderer.mcaddon$cellX();
        }
        if (columnFound && row == renderer.mcaddon$cellZ()) return null;
        return "the clouds were built round cell " + renderer.mcaddon$cellX() + ", " + renderer.mcaddon$cellZ()
            + " where a camera at " + camera + " at tick " + ticks + " stands in row " + row + " on a grid of "
            + cell + " blocks.";
    }

    private static void shade(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        boolean[][] cells = context.computeOnClient(CloudShadowClientGameTest::cells);
        Lit noon = underAndBeside(context, world, shaders, cells);
        double underCloud = noon.underCloud();
        double inTheOpen = noon.inTheOpen();
        Vec3 shaded = noon.shaded();
        Vec3 open = noon.open();
        context.runOnClient(client -> client.options.cloudStatus().set(CloudStatus.OFF));
        context.waitTicks(5);
        UngradedFrame.Frame clear = UngradedFrame.next(context);
        double withoutClouds = luminance(sceneOf(shaders, clear, shaded))
            / luminance(sceneOf(shaders, clear, open));
        McAddon.LOGGER.info("Ground under a cloud shows {} lux against {} in the open, {} of it with no clouds.",
            underCloud, inTheOpen, withoutClouds);

        context.runOnClient(client -> client.options.cloudStatus().set(CloudStatus.FANCY));
        world.getServer().runCommand("time set midnight");
        context.waitTicks(5);
        Lit midnight = underAndBeside(context, world, shaders, cells);
        McAddon.LOGGER.info("At midnight ground under a cloud shows {} lux against {} in the open.",
            midnight.underCloud(), midnight.inTheOpen());

        Assert.that(underCloud <= inTheOpen * (1 - LEAST_LOSS), () -> "ground under a cloud at " + shaded
            + " shows " + underCloud + " lux against " + inTheOpen + " lux in the open at " + open + ".");
        Assert.that(withoutClouds > 1 - LEAST_LOSS, () -> "with the clouds off the ground at " + shaded
            + " shows " + withoutClouds + " of the light at " + open + ", so something else shades it.");
        Assert.that(midnight.underCloud() > midnight.inTheOpen() * (1 - LEAST_LOSS), () -> "at midnight ground "
            + "under a cloud at " + midnight.shaded() + " shows " + midnight.underCloud() + " lux against "
            + midnight.inTheOpen() + " lux in the open at " + midnight.open() + ", so the clouds shade the moon.");
        Assert.that(underCloud >= inTheOpen * FLOOR_SHADE, () -> "ground under a cloud at " + shaded
            + " shows " + underCloud + " lux, under " + FLOOR_SHADE + " of the " + inTheOpen
            + " lux in the open at " + open + ".");
    }

    private record Lit(Vec3 shaded, Vec3 open, double underCloud, double inTheOpen) {
    }

    /**
     * Lays white concrete over a point the way to the light leaves under a cloud and one it leaves in
     * the open, looks down on both and reads their scene light.
     */
    private static Lit underAndBeside(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, boolean[][] cells) {
        Vec3[] pair = context.computeOnClient(client -> pairUnderAndBeside(cells,
            client.level.getGameTime(), Math.toRadians(CameraSkyLight.sunAngle())));
        Assert.that(pair != null, () -> "no ground within " + SEARCH + " blocks of z " + SEARCH_Z + " has a cloud "
            + "and the open sky between it and the light " + APART + " blocks apart; " + cloudy(cells)
            + " of the " + cells.length + " by " + cells[0].length + " cells hold a cloud.");
        Vec3 shaded = pair[0];
        Vec3 open = pair[1];
        Vec3 middle = shaded.add(open).scale(0.5);
        world.getServer().runCommand("tp @a " + middle.x + " " + (Stage.FLOOR + CAMERA_HEIGHT) + " " + middle.z);
        context.waitFor(client -> Math.abs(client.player.getX() - middle.x) < 1e-3
            && Math.abs(client.player.getZ() - middle.z) < 1e-3);
        Worlds.waitForChunks(world);
        int west = (int) Math.floor(middle.x - APART);
        int north = (int) Math.floor(middle.z - APART);
        world.getServer().runCommand("fill " + west + " " + (Stage.FLOOR + 1) + " " + north + " "
            + (west + 2 * APART) + " " + (Stage.FLOOR + CLEARED) + " " + (north + 2 * APART) + " minecraft:air");
        world.getServer().runCommand("fill " + west + " " + Stage.FLOOR + " " + north + " " + (west + 2 * APART)
            + " " + Stage.FLOOR + " " + (north + 2 * APART) + " minecraft:white_concrete");
        context.waitTicks(5);
        Stage.lookAt(context, middle);
        context.waitTicks(10);
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        return new Lit(shaded, open, luminance(sceneOf(shaders, frame, shaded)),
            luminance(sceneOf(shaders, frame, open)));
    }

    /** Which cells of Java's cloud texture hold a cloud, by the alpha `CloudRenderer` asks for. */
    private static boolean[][] cells(net.minecraft.client.Minecraft client) {
        try (InputStream in = client.getResourceManager().open(CLOUDS); NativeImage image = NativeImage.read(in)) {
            boolean[][] cells = new boolean[image.getWidth()][image.getHeight()];
            for (int x = 0; x < image.getWidth(); x++) {
                for (int z = 0; z < image.getHeight(); z++) cells[x][z] = (image.getPixel(x, z) >>> 24) >= 10;
            }
            return cells;
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    private static long cloudy(boolean[][] cells) {
        long count = 0;
        for (boolean[] column : cells) {
            for (boolean cell : column) count += cell ? 1 : 0;
        }
        return count;
    }

    /**
     * A point of the floor whose way to the sun crosses a cloud cell all through the slab, and one no
     * more than {@link #APART} blocks off whose way crosses none, each kept {@link #MARGIN} blocks from
     * any cell's edge; null where the search finds no such pair.
     */
    private static Vec3[] pairUnderAndBeside(boolean[][] cells, long gameTime, double sunAngle) {
        double drift = Math.floorMod(gameTime, cells.length * CloudGrid.TICKS_PER_CELL)
            * (double) CloudGrid.DRIFT_PER_TICK;
        for (int x = -SEARCH; x <= SEARCH; x++) {
            for (int z = SEARCH_Z - SEARCH; z <= SEARCH_Z + SEARCH; z++) {
                Vec3 under = new Vec3(x + 0.5, Stage.FLOOR + 1, z + 0.5);
                if (!coveredAllThrough(cells, drift, sunAngle, under, true)) continue;
                for (int dx = -APART; dx <= APART; dx++) {
                    for (int dz = -APART; dz <= APART; dz++) {
                        Vec3 open = under.add(dx, 0, dz);
                        if (dx * dx + dz * dz <= APART * APART
                            && coveredAllThrough(cells, drift, sunAngle, open, false)) {
                            return new Vec3[] {under, open};
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Whether every height of the slab, and every point within the margin of it, is cloud (or none is). */
    private static boolean coveredAllThrough(boolean[][] cells, double drift, double sunAngle, Vec3 ground,
        boolean cloud) {
        double bottom = 192.33;
        for (double height = bottom; height <= bottom + CLOUD_THICKNESS; height += 1) {
            // The way to the sun runs toward -x as it rises, (-sin a, cos a, 0).
            double x = ground.x - Math.tan(sunAngle) * (height - ground.y);
            for (double side = -MARGIN; side <= MARGIN; side += MARGIN) {
                for (double ahead = -MARGIN; ahead <= MARGIN; ahead += MARGIN) {
                    if (cloudAt(cells, drift, x + side, ground.z + ahead) != cloud) return false;
                }
            }
        }
        return true;
    }

    /** Whether a cloud stands over the column at `x`, `z` on Bedrock's grid, `drift` blocks on. */
    private static boolean cloudAt(boolean[][] cells, double drift, double x, double z) {
        int cellX = Math.floorMod((int) Math.floor((x + drift) / CloudGrid.CELL), cells.length);
        int cellZ = Math.floorMod((int) Math.floor(z / CloudGrid.CELL), cells[0].length);
        return cells[cellX][cellZ];
    }

    private static float[] sceneOf(VibrantShaders shaders, UngradedFrame.Frame frame, Vec3 point) {
        int[] place = shaders.placeOf(point, frame.width(), frame.height());
        return frame.sceneAt(place[0], place[1]);
    }

    private static double luminance(float[] colour) {
        return 0.2126 * colour[0] + 0.7152 * colour[1] + 0.0722 * colour[2];
    }
}
