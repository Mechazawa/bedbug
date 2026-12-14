package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Java's clouds shade the sun under Bedbug Vibrant, as Bedrock's clouds do, down to 0.6 of it.
 *
 * At noon, with the clock stopped, the test works out from Java's cloud texture which ground the way
 * to the sun leaves under a cloud cell and which it leaves in the open, as Java's `CloudRenderer`
 * places and moves the cells, and lays white concrete over two such points. Seen from above in the
 * scene light the colour grade reads, the ground under the cloud is darker than the ground beside it,
 * by the shade on its sunlight alone: its light is the sky ambient plus at least 0.6 of the sun. With
 * the clouds turned off the two points are lit alike. At midnight, with the moon the light, the two
 * points are lit alike under the clouds too: Bedrock's clouds cast no shadow while the sun is below
 * the horizon (read from the Bedrock client 1.26.65.1).
 */
public final class CloudShadowClientGameTest implements FabricClientGameTest {
    private static final Identifier CLOUDS = Identifier.withDefaultNamespace("textures/environment/clouds.png");
    private static final double CELL = 12;
    private static final double CLOUD_THICKNESS = 4;
    /** The points stay this far from every cell's edge, past the width a cloud shadow's edge fades over. */
    private static final double MARGIN = 2.5;
    /** How far from the stage the search for a pair of points reaches. */
    private static final int SEARCH = 72;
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
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tick freeze");
            CloudStatus clouds = context.computeOnClient(client -> client.options.cloudStatus().get());
            context.runOnClient(client -> {
                Platform.hideHud(client, true);
                client.options.cloudStatus().set(CloudStatus.FANCY);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
            });
            context.waitTicks(5);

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

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                client.options.cloudStatus().set(clouds);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("tick unfreeze");
            world.getServer().runCommand("gamerule advance_time true");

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
        Assert.that(pair != null, () -> "no ground within " + SEARCH + " blocks of the stage has a cloud "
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
        double drift = Math.floorMod(gameTime, cells.length * 400L) * 0.03;
        for (int x = -SEARCH; x <= SEARCH; x++) {
            for (int z = -SEARCH; z <= SEARCH; z++) {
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

    /** Whether Java draws a cloud over the column at `x`, `z`, as `CloudRenderer.render` places its cells. */
    private static boolean cloudAt(boolean[][] cells, double drift, double x, double z) {
        int cellX = Math.floorMod((int) Math.floor((x + drift) / CELL), cells.length);
        int cellZ = Math.floorMod((int) Math.floor((z + 3.96) / CELL), cells[0].length);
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
