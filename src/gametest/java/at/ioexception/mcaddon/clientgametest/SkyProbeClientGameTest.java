package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.render.CloudGrid;
import at.ioexception.mcaddon.client.render.MadeImages;
import at.ioexception.mcaddon.client.render.ProbeSky;
import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.StarMap;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.phys.Vec3;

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
 * colour grade reads. At midnight on the first night, with the full moon overhead, looking up, the
 * moon's disc reaches 2.1 degrees from its middle and not 2.7: Bedrock draws the 8 by 8 core of its
 * tile over 4.77 degrees, where Java's quad would carry it over 5.65.
 *
 * The probe holds Java's star field and the first night's full moon tile once a world is open. A
 * mirror cannot show either at night: a metal reflects the brighter of the probe and the ambient floor
 * of the lighting, and the floor outshines the night sky and its stars, while the moon in a mirror
 * stands under the highlight the moon's own light leaves on it.
 *
 * In the morning (3000), under a cloud cell straight overhead, the mirror shows the cloud in the colour
 * the frame shows it, where the same mirror under the open sky shows the sky's colour.
 */
public final class SkyProbeClientGameTest implements FabricClientGameTest {
    private static final Identifier CLOUDS = Identifier.withDefaultNamespace("textures/environment/clouds.png");
    private static final Identifier FULL_MOON = Identifier.withDefaultNamespace(
        "textures/environment/celestial/moon/full_moon.png");
    private static final int MOON_TILE = 32;
    private static final double EYE_OVER_FLOOR = 3;
    private static final double INSIDE_DISC = 2.1;
    private static final double OUTSIDE_DISC = 2.7;
    /** The light past the disc's edge is under this share of the light inside it, over the sky. */
    private static final double HALO_SHARE = 0.25;
    /** The sky beside the moon is read this far from its middle, past its tile. */
    private static final double BESIDE_MOON = 13;
    /** How far, as a natural logarithm, a ratio may stand from what it should be. */
    private static final double SAME_RATIO = 0.3;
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
                PlatformRender.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.PBR, true);
                VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true);
                Reflections.OPTION.set(Reflections.OFF);
            });
            try {
                world.getServer().runCommand("time set 18000");
                moon(context, world, shaders);
                probeImages(context);
                context.runOnClient(client -> client.options.cloudStatus().set(CloudStatus.FANCY));
                world.getServer().runCommand("time set 3000");
                underTheClouds(context, world, shaders);
            } finally {
                context.runOnClient(client -> {
                    client.options.cloudStatus().set(clouds);
                    VibrantParts.set(VibrantVisuals.PBR, false);
                    VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false);
                    PlatformRender.hideHud(client, false);
                });
                world.getServer().runCommand("tick unfreeze");
                world.getServer().runCommand("gamerule advance_time true");
            }
        }
    }

    /** Asserts the moon's disc is Bedrock's size. */
    private static void moon(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        stand(context, world, 0.5, 0.5, -90);
        UngradedFrame.Frame up = UngradedFrame.next(context);
        Vec3 eye = eye(context);
        Vec3 moon = context.computeOnClient(client -> body(client, true));
        Vec3 along = new Vec3(0, 0, 1);
        double skyUp = besideMoon(shaders, up, eye, moon);
        double inside = luminance(seen(shaders, up, eye, tilted(moon, along, INSIDE_DISC))) - skyUp;
        double outside = luminance(seen(shaders, up, eye, tilted(moon, along, OUTSIDE_DISC))) - skyUp;

        McAddon.LOGGER.info("The moon shows {} over the sky inside its disc and {} past it.", inside, outside);
        Assert.that(outside < inside * HALO_SHARE, () -> "the moon shows " + outside + " over the sky " + OUTSIDE_DISC
            + " degrees from its middle against " + inside + " at " + INSIDE_DISC + ", though Bedrock's disc spans"
            + " 4.77 degrees.");
    }

    /** Asserts the probe holds Java's star field and tonight's moon tile, the full moon on the first night. */
    private static void probeImages(ClientGameTestContext context) {
        context.waitTicks(2);
        String fault = context.computeOnClient(client -> {
            NativeImage stars = MadeImages.pixels(ProbeSky.STARS);
            NativeImage moon = MadeImages.pixels(ProbeSky.MOON);
            if (stars == null || stars.getWidth() != StarMap.SIZE) return "the probe holds no star map";
            if (moon == null || moon.getWidth() != MOON_TILE) return "the probe holds no moon tile";
            try (InputStream in = client.getResourceManager().open(FULL_MOON);
                 NativeImage full = NativeImage.read(in)) {
                for (int x = 0; x < MOON_TILE; x++) {
                    for (int y = 0; y < MOON_TILE; y++) {
                        if (full.getPixel(x, y) != moon.getPixel(x, y)) {
                            return "the probe's moon tile is not the full moon";
                        }
                    }
                }
            } catch (IOException unreadable) {
                throw new UncheckedIOException(unreadable);
            }
            return null;
        });
        Assert.that(fault == null, () -> fault + ".");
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
        float[][] cloudSeen = upAndInTheMirror(context, world, shaders,
            (cloudColumn + 0.5 - drift) * CloudGrid.CELL, z);
        float[][] openSeen = upAndInTheMirror(context, world, shaders,
            (openColumn + 0.5 - drift) * CloudGrid.CELL, z);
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
        return context.computeOnClient(client -> PlatformRender.mainCamera(client).position());
    }

    /** The way to the sun or the moon as Java draws it: turned -90 degrees about Y, then by its angle about X. */
    private static Vec3 body(Minecraft client, boolean moon) {
        float angle = (float) Math.toRadians(PlatformRender.mainCamera(client).attributeProbe()
            .getValue(moon ? EnvironmentAttributes.MOON_ANGLE : EnvironmentAttributes.SUN_ANGLE, 1f));
        return new Vec3(-Math.sin(angle), Math.cos(angle), 0);
    }

    /** `direction` turned `degrees` toward `toward`. */
    private static Vec3 tilted(Vec3 direction, Vec3 toward, double degrees) {
        double radians = Math.toRadians(degrees);
        return direction.scale(Math.cos(radians)).add(toward.scale(Math.sin(radians))).normalize();
    }

    /** The median of the sky's light round the moon, each point {@link #BESIDE_MOON} degrees from it. */
    private static double besideMoon(VibrantShaders shaders, UngradedFrame.Frame frame, Vec3 eye, Vec3 moon) {
        List<Double> sky = new ArrayList<>();
        for (int step = 0; step < 8; step++) {
            double turn = Math.PI * step / 4;
            Vec3 toward = new Vec3(Math.cos(turn), 0, Math.sin(turn));
            Vec3 direction = tilted(moon, toward, BESIDE_MOON);
            sky.add(luminance(seen(shaders, frame, eye, direction)));
        }
        return median(sky);
    }

    private static float[] seen(VibrantShaders shaders, UngradedFrame.Frame frame, Vec3 eye, Vec3 direction) {
        int[] place = shaders.placeOf(eye.add(direction.scale(100)), frame.width(), frame.height());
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
