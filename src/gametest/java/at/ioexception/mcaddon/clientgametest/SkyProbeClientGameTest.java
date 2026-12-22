package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.render.CloudGrid;
import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.StarMap;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Bedbug Vibrant's sky probe holds the moon, the stars and the clouds, as Bedrock's does, and the frame
 * draws the moon at Bedrock's size.
 *
 * The player stands over a floor of `tp:mirror`, a smooth metal, with PBR and Sky Scattering on and
 * Reflections off, so the mirror shows the probe alone, and reads the frame in the scene light the
 * colour grade reads. At midnight on the first night, with the full moon overhead:
 *
 * - Looking up, the moon's disc reaches 2.1 degrees from its middle and not 2.7: Bedrock draws the 8 by
 *   8 core of its tile over 4.77 degrees, where Java's quad would carry it over 5.65.
 * - The moon over the sky beside it is {@link #MOON_EMISSIVE} times as bright in the frame as in the
 *   mirror, since the probe's moon takes none of the frame's emissive multiplier of 10.
 * - Where Java's star map holds a star, the mirror stands brighter than the mirror a few texels away,
 *   and where it holds none it does not.
 *
 * At noon, under a cloud cell straight overhead, the mirror shows the cloud in the colour the frame
 * shows it, where the same mirror under the open sky shows the sky's colour.
 */
public final class SkyProbeClientGameTest implements FabricClientGameTest {
    private static final Identifier CLOUDS = Identifier.withDefaultNamespace("textures/environment/clouds.png");
    private static final double EYE_OVER_FLOOR = 3;
    private static final double INSIDE_DISC = 2.1;
    private static final double OUTSIDE_DISC = 2.7;
    /** The light past the disc's edge is under this share of the light inside it, over the sky. */
    private static final double HALO_SHARE = 0.25;
    /** The sky beside the moon is read this far from its middle, past its tile. */
    private static final double BESIDE_MOON = 13;
    private static final double MOON_EMISSIVE = 11;
    /** How far, as a natural logarithm, a ratio may stand from what it should be. */
    private static final double SAME_RATIO = 0.3;
    /** Stars are read within this many degrees of the zenith, and outside {@link #BESIDE_MOON}. */
    private static final double STAR_CONE = 35;
    /** A star map texel this lit or more counts as a star, one with nothing as none. */
    private static final float LIT_TEXEL = 0.4f;
    /** Texels a star's neighbours are read at, in the star map. */
    private static final int NEIGHBOUR = 3;
    private static final int STARS_READ = 24;
    /** The stars stand over their neighbours by at least this many times the dark texels do. */
    private static final double STAR_OVER_DARK = 4;
    /** The row of cloud cells the clouds are read under, which holds a cloud in about half its cells. */
    private static final int CLOUD_ROW = 44;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tick freeze");
            world.getServer().runCommand("fill -8 " + Stage.FLOOR + " -8 8 " + Stage.FLOOR + " 8 tp:mirror");
            CloudStatus clouds = context.computeOnClient(client -> client.options.cloudStatus().get());
            context.runOnClient(client -> {
                Platform.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.PBR, true);
                VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true);
                Reflections.OPTION.set(Reflections.OFF);
            });
            try {
                world.getServer().runCommand("time set 18000");
                moonAndStars(context, world, shaders);
                context.runOnClient(client -> client.options.cloudStatus().set(CloudStatus.FANCY));
                world.getServer().runCommand("time set noon");
                underTheClouds(context, world, shaders);
            } finally {
                context.runOnClient(client -> {
                    client.options.cloudStatus().set(clouds);
                    VibrantParts.set(VibrantVisuals.PBR, false);
                    VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false);
                    Platform.hideHud(client, false);
                });
                world.getServer().runCommand("tick unfreeze");
                world.getServer().runCommand("gamerule advance_time true");
            }
        }
    }

    private static void moonAndStars(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        stand(context, world, 0.5, 0.5, -90);
        UngradedFrame.Frame up = UngradedFrame.next(context);
        Vec3 eye = eye(context);
        Vec3 moon = context.computeOnClient(client -> body(client, true));
        Vec3 along = new Vec3(0, 0, 1);
        double inside = luminance(seen(shaders, up, eye, tilted(moon, along, INSIDE_DISC)));
        double outside = luminance(seen(shaders, up, eye, tilted(moon, along, OUTSIDE_DISC)));
        double skyUp = besideMoon(shaders, up, eye, moon, false);
        double frameMoon = luminance(seen(shaders, up, eye, tilted(moon, along, INSIDE_DISC))) - skyUp;

        stand(context, world, 0.5, 0.5, 90);
        UngradedFrame.Frame down = UngradedFrame.next(context);
        double skyMirror = besideMoon(shaders, down, eye, moon, true);
        double mirrorMoon = luminance(mirrored(shaders, down, eye, tilted(moon, along, INSIDE_DISC))) - skyMirror;
        double[] stars = stars(context, shaders, down, eye, moon);

        double moonRatio = (frameMoon / skyUp) / (mirrorMoon / skyMirror);
        McAddon.LOGGER.info("The moon shows {} over the sky inside its disc and {} past it; over the sky it is {}"
            + " times as bright in the frame as in the mirror. Stars stand {} over the mirror beside them, dark"
            + " texels {}.", inside - skyUp, outside - skyUp, moonRatio, stars[0], stars[1]);
        Assert.that(outside - skyUp < (inside - skyUp) * HALO_SHARE, () -> "the moon shows " + (outside - skyUp)
            + " over the sky " + OUTSIDE_DISC + " degrees from its middle against " + (inside - skyUp) + " at "
            + INSIDE_DISC + ", though Bedrock's disc spans 4.77 degrees.");
        Assert.that(Math.abs(Math.log(moonRatio / MOON_EMISSIVE)) < SAME_RATIO, () -> "over the sky the moon is "
            + moonRatio + " times as bright in the frame as in the mirror, where the probe's moon takes none of"
            + " the frame's emissive multiplier of 10.");
        Assert.that(stars[0] > 0 && stars[0] > STAR_OVER_DARK * stars[1], () -> "the mirror stands " + stars[0]
            + " over its neighbours where Java's stars are and " + stars[1] + " where none is.");
    }

    /**
     * The median light the mirror shows over its neighbours where the star map holds a star, and the median
     * size of the same where it holds none.
     */
    private static double[] stars(ClientGameTestContext context, VibrantShaders shaders, UngradedFrame.Frame down,
        Vec3 eye, Vec3 moon) {
        float starAngle = context.computeOnClient(client -> (float) Math.toRadians(Platform.mainCamera(client)
            .attributeProbe().getValue(EnvironmentAttributes.STAR_ANGLE, 1f)));
        float[] light = StarMap.texels();
        List<Double> lit = new ArrayList<>();
        List<Double> dark = new ArrayList<>();
        for (int row = NEIGHBOUR; row < StarMap.SIZE - NEIGHBOUR; row++) {
            for (int column = NEIGHBOUR; column < StarMap.SIZE - NEIGHBOUR; column++) {
                float here = light[row * StarMap.SIZE + column];
                boolean star = here >= LIT_TEXEL;
                if (!star && here > 0) continue;
                if (star ? lit.size() >= STARS_READ : dark.size() >= STARS_READ || (row + column) % 7 != 0) continue;
                Vec3 direction = world(column, row, starAngle);
                double fromZenith = Math.toDegrees(Math.acos(direction.y));
                if (fromZenith > STAR_CONE || angle(direction, moon) < BESIDE_MOON) continue;
                double around = 0;
                boolean neighboursDark = true;
                for (int[] step : new int[][] {{NEIGHBOUR, 0}, {-NEIGHBOUR, 0}, {0, NEIGHBOUR}, {0, -NEIGHBOUR}}) {
                    neighboursDark &= light[(row + step[1]) * StarMap.SIZE + column + step[0]] == 0;
                    around += luminance(mirrored(shaders, down, eye, world(column + step[0], row + step[1],
                        starAngle))) / 4;
                }
                if (!neighboursDark) continue;
                double over = luminance(mirrored(shaders, down, eye, direction)) - around;
                (star ? lit : dark).add(star ? over : Math.abs(over));
            }
        }
        Assert.that(lit.size() >= STARS_READ / 2, () -> "only " + lit.size() + " stars lie within " + STAR_CONE
            + " degrees of the zenith.");
        return new double[] {median(lit), median(dark)};
    }

    private static void underTheClouds(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        boolean[][] cells = context.computeOnClient(SkyProbeClientGameTest::cells);
        long gameTime = context.computeOnClient(client -> client.level.getGameTime());
        double drift = CloudGrid.driftCells(gameTime);
        int cloud = -1;
        int open = -1;
        for (int column = 0; column < cells.length && (cloud < 0 || open < 0); column++) {
            boolean here = cells[column][CLOUD_ROW];
            boolean sameBeside = cells[Math.floorMod(column - 1, cells.length)][CLOUD_ROW] == here
                && cells[(column + 1) % cells.length][CLOUD_ROW] == here;
            if (!sameBeside) continue;
            if (here && cloud < 0) cloud = column;
            if (!here && open < 0) open = column;
        }
        int cloudColumn = cloud;
        int openColumn = open;
        Assert.that(cloud >= 0 && open >= 0, () -> "row " + CLOUD_ROW + " of the cloud texture has no cloud cell"
            + " or no open one between two of the same.");
        double z = (CLOUD_ROW + 0.5) * CloudGrid.CELL;
        float[][] cloudSeen = upAndInTheMirror(context, world, shaders, (cloudColumn + 0.5 - drift) * CloudGrid.CELL, z);
        float[][] openSeen = upAndInTheMirror(context, world, shaders, (openColumn + 0.5 - drift) * CloudGrid.CELL, z);
        world.getServer().runCommand("tp @a 0.5 " + (Stage.FLOOR + 1) + " 0.5 0 0");
        McAddon.LOGGER.info("Under a cloud the frame shows {} looking up and the mirror {}; under the open sky {}"
            + " and {}.", Arrays.toString(cloudSeen[0]), Arrays.toString(cloudSeen[1]), Arrays.toString(openSeen[0]),
            Arrays.toString(openSeen[1]));
        double cloudFrame = blueOverRed(cloudSeen[0]);
        double cloudMirror = blueOverRed(cloudSeen[1]);
        double openFrame = blueOverRed(openSeen[0]);
        Assert.that(Math.abs(Math.log(cloudFrame / openFrame)) > SAME_RATIO / 2, () -> "the cloud overhead shows a"
            + " blue over red of " + cloudFrame + " in the frame and the open sky " + openFrame + ", so the clouds"
            + " are not drawn.");
        Assert.that(Math.abs(Math.log(cloudMirror / cloudFrame)) < SAME_RATIO / 2, () -> "the mirror under a cloud"
            + " shows a blue over red of " + cloudMirror + " where the frame shows the cloud at " + cloudFrame
            + " and the open sky at " + openFrame + ".");
        double brighter = (luminance(cloudSeen[1]) / luminance(openSeen[1])) / (luminance(cloudSeen[0])
            / luminance(openSeen[0]));
        Assert.that(Math.abs(Math.log(brighter)) < SAME_RATIO, () -> "against the open sky the cloud is " + brighter
            + " times as bright in the mirror as in the frame.");
    }

    /** What the frame shows straight up from a mirror at `x` `z`, and what the mirror shows straight down. */
    private static float[][] upAndInTheMirror(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, double x, double z) {
        int blockX = (int) Math.floor(x);
        int blockZ = (int) Math.floor(z);
        world.getServer().runCommand("tp @a " + x + " " + (Stage.FLOOR + 1 + EYE_OVER_FLOOR) + " " + z + " 0 90");
        context.waitFor(client -> Math.abs(client.player.getZ() - z) < 1e-3 && Math.abs(client.player.getX() - x)
            < 1e-3);
        Worlds.waitForChunks(world);
        world.getServer().runCommand("fill " + (blockX - 4) + " " + (Stage.FLOOR + 1) + " " + (blockZ - 4) + " "
            + (blockX + 4) + " " + (Stage.FLOOR + 60) + " " + (blockZ + 4) + " minecraft:air");
        world.getServer().runCommand("fill " + (blockX - 4) + " " + Stage.FLOOR + " " + (blockZ - 4) + " "
            + (blockX + 4) + " " + Stage.FLOOR + " " + (blockZ + 4) + " tp:mirror");
        context.waitTicks(10);
        UngradedFrame.Frame down = UngradedFrame.next(context);
        float[] mirror = down.sceneAt(down.width() / 2, down.height() / 2);
        world.getServer().runCommand("tp @a " + x + " " + (Stage.FLOOR + 1 + EYE_OVER_FLOOR) + " " + z + " 0 -90");
        context.waitTicks(10);
        UngradedFrame.Frame up = UngradedFrame.next(context);
        return new float[][] {up.sceneAt(up.width() / 2, up.height() / 2), mirror};
    }

    private static void stand(ClientGameTestContext context, TestSingleplayerContext world, double x, double z,
        float pitch) {
        world.getServer().runCommand("tp @a " + x + " " + (Stage.FLOOR + 1 + EYE_OVER_FLOOR) + " " + z + " 0 "
            + pitch);
        context.waitFor(client -> Math.abs(client.player.getXRot() - pitch) < 1e-3);
        context.waitTicks(10);
    }

    private static Vec3 eye(ClientGameTestContext context) {
        return context.computeOnClient(client -> Platform.mainCamera(client).position());
    }

    /** The way to the sun or the moon as Java draws it: turned -90 degrees about Y, then by its angle about X. */
    private static Vec3 body(Minecraft client, boolean moon) {
        float angle = (float) Math.toRadians(Platform.mainCamera(client).attributeProbe()
            .getValue(moon ? EnvironmentAttributes.MOON_ANGLE : EnvironmentAttributes.SUN_ANGLE, 1f));
        return new Vec3(-Math.sin(angle), Math.cos(angle), 0);
    }

    /** `direction` turned `degrees` toward `toward`. */
    private static Vec3 tilted(Vec3 direction, Vec3 toward, double degrees) {
        double radians = Math.toRadians(degrees);
        return direction.scale(Math.cos(radians)).add(toward.scale(Math.sin(radians))).normalize();
    }

    private static double angle(Vec3 first, Vec3 second) {
        return Math.toDegrees(Math.acos(Math.clamp(first.dot(second), -1, 1)));
    }

    /** The world direction of a star map texel's middle, with Java's stars turned by `starAngle`. */
    private static Vec3 world(int column, int row, float starAngle) {
        Vector3f local = StarMap.fromOctahedral(new Vector2f(column + 0.5f, row + 0.5f).div(StarMap.SIZE));
        double cos = Math.cos(starAngle);
        double sin = Math.sin(starAngle);
        double y = local.y * cos - local.z * sin;
        double z = local.y * sin + local.z * cos;
        return new Vec3(-z, y, local.x);
    }

    /** The median of the sky's light round the moon, each point {@link #BESIDE_MOON} degrees from it. */
    private static double besideMoon(VibrantShaders shaders, UngradedFrame.Frame frame, Vec3 eye, Vec3 moon,
        boolean inTheMirror) {
        List<Double> sky = new ArrayList<>();
        for (int step = 0; step < 8; step++) {
            double turn = Math.PI * step / 4;
            Vec3 toward = new Vec3(Math.cos(turn), 0, Math.sin(turn));
            Vec3 direction = tilted(moon, toward, BESIDE_MOON);
            sky.add(luminance(inTheMirror ? mirrored(shaders, frame, eye, direction) : seen(shaders, frame, eye,
                direction)));
        }
        return median(sky);
    }

    private static float[] seen(VibrantShaders shaders, UngradedFrame.Frame frame, Vec3 eye, Vec3 direction) {
        int[] place = shaders.placeOf(eye.add(direction.scale(100)), frame.width(), frame.height());
        return frame.sceneAt(place[0], place[1]);
    }

    /** What the mirror floor shows where it reflects `direction` to the eye. */
    private static float[] mirrored(VibrantShaders shaders, UngradedFrame.Frame frame, Vec3 eye, Vec3 direction) {
        double down = (eye.y - (Stage.FLOOR + 1)) / direction.y;
        Vec3 onFloor = eye.add(direction.x * down, -direction.y * down, direction.z * down);
        int[] place = shaders.placeOf(onFloor, frame.width(), frame.height());
        return frame.sceneAt(place[0], place[1]);
    }

    /** Which cells of Java's cloud texture hold a cloud, by the alpha `CloudRenderer` asks for. */
    private static boolean[][] cells(Minecraft client) {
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

    private static double median(List<Double> values) {
        List<Double> sorted = new ArrayList<>(values);
        sorted.sort(Double::compare);
        return sorted.isEmpty() ? 0 : sorted.get(sorted.size() / 2);
    }

    private static double blueOverRed(float[] colour) {
        return colour[2] / Math.max(colour[0], 1e-9);
    }

    private static double luminance(float[] colour) {
        return 0.2126 * colour[0] + 0.7152 * colour[1] + 0.0722 * colour[2];
    }
}
