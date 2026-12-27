package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.WeatherWeights;
import at.ioexception.mcaddon.platform.Platform;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/**
 * While Bedbug Vibrant lights with Bedrock's light, rain is lit as Bedrock's weather pass lights it: its
 * texel times the sky ambient whole (`Sky.rgb Sky.w`) and the directional light times the texel once
 * more, with no facing and no shadow (FINDINGS-RE section 63.7).
 *
 * The player stands at noon in plains and looks south at a wall of black concrete, whose face the sun
 * never reaches, over a floor of the same. The middle of the frame is averaged over many frames before
 * the colour grade, once in clear weather and once in full rain. A drop's share of a pixel is not
 * known, but it is the same in every channel, and a drop's light is Java's rain texture, weighed by
 * its alpha and decoded as the pack decodes it, lit by Bedrock's light, up to one scale. Red and green
 * then give the share the drops cover and that scale, and the blue has to follow. Lit by Java's light
 * map, as every translucent draw with no program of its own is, the rain took the light map's near
 * white, which leaves its drops less than half as blue against their red.
 *
 * The block light of a drop is that at the top of its column (FINDINGS-RE section 93.1). At midnight,
 * light blocks on the floor, the top of the columns in view, light the rain over them. Light blocks
 * floating by the camera, 17 blocks over the floor, leave the column tops dark, and so the rain.
 * Bedrock's map quantises the light (FINDINGS-RE section 115.6), which leaves nothing of level 1: rain
 * over light blocks of level 1 on the floor adds as much red as rain over dark column tops, where the
 * warm curve unquantised would add about half as much again.
 */
public final class WeatherLightClientGameTest implements FabricClientGameTest {
    private static final int WALL = 9;
    private static final int FRAMES = 40;
    private static final int RAIN_TICKS = 140;
    /** How far the blue may miss, as a share of the drops' own blue. */
    private static final float TOLERANCE = 0.1f;
    /** The height of the floating light blocks, too far over the floor to light it. */
    private static final int HIGH = Stage.FLOOR + 18;
    private static final int LIT_REACH = 12;
    /** How many times the light a drop over a lit column top adds to the frame the dark one's. */
    private static final float LIT_GAIN = 3;
    /** How much of the lit gain floating lights may add to the rain over dark column tops. */
    private static final float FLOATING_SHARE = 0.2f;
    /** How far the rain over column tops at block light 1, which Bedrock's map quantises to none, may move. */
    private static final float FAINT_SHARE = 0.05f;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("gamerule advance_weather false");
            world.getServer().runCommand("fill -8 " + Stage.FLOOR + " " + WALL + " 8 " + (Stage.FLOOR + 14) + " "
                + WALL + " minecraft:black_concrete");
            world.getServer().runCommand("fill -8 " + Stage.FLOOR + " -8 8 " + Stage.FLOOR + " " + WALL
                + " minecraft:black_concrete");
            world.getServer().runCommand("fillbiome -24 100 -24 24 150 24 minecraft:plains");
            world.getServer().runCommand("weather clear");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, true);
                Platform.hideHud(client, true);
            });
            Worlds.waitForChunks(world);
            context.waitTicks(20);

            float[] clear = averaged(context);
            world.getServer().runCommand("weather rain");
            context.waitFor(client -> client.level.getRainLevel(1) >= 1, RAIN_TICKS);
            context.runOnClient(client -> WeatherWeights.settle());
            context.waitTicks(10);
            float[] rainy = averaged(context);
            float[] wanted = context.computeOnClient(client -> {
                float[][] texel = rainTexel(client.getResourceManager().getResource(
                    Identifier.withDefaultNamespace("textures/environment/rain.png")).orElseThrow());
                SurfaceLight.Ambient ambient = CameraSkyLight.ambient();
                Vector3f sky = new Vector3f(ambient.skyColour()).mul(ambient.skyStrength());
                Vector3f directional = CameraSkyLight.directional(Platform.mainCamera(client), 1)
                    .mul(SurfaceLight.DIRECT / SurfaceLight.PER_LUX);
                return new float[] {
                    texel[0][0] * sky.x + texel[1][0] * directional.x,
                    texel[0][1] * sky.y + texel[1][1] * directional.y,
                    texel[0][2] * sky.z + texel[1][2] * directional.z};
            });

            blockLight(context, world);

            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("gamerule advance_weather true");
            world.getServer().runCommand("gamerule advance_time true");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                Platform.hideHud(client, false);
            });

            // In rain each channel of the frame is the background where no drop lies and a drop's light
            // where one does: rainy = clear (1 - covered) + scale wanted. Red and green give the share
            // covered and the scale, and blue has to follow from them.
            float determinant = -clear[0] * wanted[1] + clear[1] * wanted[0];
            float left = rainy[0] - clear[0];
            float right = rainy[1] - clear[1];
            float covered = (left * wanted[1] - right * wanted[0]) / determinant;
            float scale = (-clear[0] * right + clear[1] * left) / determinant;
            float blue = clear[2] * (1 - covered) + scale * wanted[2];
            Assert.that(covered > 0 && covered < 1 && scale > 0, () -> "in rain the frame went from "
                + Arrays.toString(clear) + " to " + Arrays.toString(rainy) + ", which no share of drops lit as "
                + Arrays.toString(wanted) + " gives.");
            Assert.that(Math.abs(rainy[2] - blue) <= TOLERANCE * scale * wanted[2], () -> "in rain the frame's blue "
                + "came out at " + rainy[2] + " where drops lit by Bedrock's weather light give " + blue + " (from "
                + Arrays.toString(clear) + " to " + Arrays.toString(rainy) + ").");
        }
    }

    private static void blockLight(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("weather clear");
        world.getServer().runCommand("time set midnight");
        world.getServer().runCommand("fill -" + LIT_REACH + " " + Stage.FLOOR + " -" + LIT_REACH + " " + LIT_REACH + " "
            + Stage.FLOOR + " " + (WALL - 1) + " minecraft:black_concrete");
        world.getServer().runCommand("fill -8 " + Stage.FLOOR + " " + WALL + " 8 " + (HIGH + 10) + " " + WALL
            + " minecraft:black_concrete");
        context.waitFor(client -> client.level.getRainLevel(1) <= 0, RAIN_TICKS);
        context.runOnClient(client -> WeatherWeights.settle());
        float[][] clear = gains(context, world);

        world.getServer().runCommand("weather rain");
        context.waitFor(client -> client.level.getRainLevel(1) >= 1, RAIN_TICKS);
        context.runOnClient(client -> WeatherWeights.settle());
        float[][] rainy = gains(context, world);

        float dark = rainy[0][1] - clear[0][1];
        float lit = rainy[1][1] - clear[1][1];
        float darkHigh = rainy[2][1] - clear[2][1];
        float floating = rainy[3][1] - clear[3][1];
        float darkRed = rainy[0][0] - clear[0][0];
        float faintRed = rainy[4][0] - clear[4][0];
        Assert.that(lit > LIT_GAIN * Math.max(dark, 0), () -> "rain over lit column tops added " + lit
            + " to the frame's green, against " + dark + " over dark ones.");
        Assert.that(floating - darkHigh < FLOATING_SHARE * lit, () -> "rain by floating lights over dark column"
            + " tops added " + floating + " to the frame's green, against " + darkHigh + " with no lights and "
            + lit + " over lit tops.");
        Assert.that(Math.abs(faintRed - darkRed) < FAINT_SHARE * Math.abs(darkRed), () -> "rain over column"
            + " tops at block light 1 added " + faintRed + " to the frame's red, against " + darkRed
            + " over dark ones.");
    }

    /**
     * The frame's scene light with no light and with light blocks of level 15 on the floor, seen from the
     * floor, then with no light and with light blocks floating round the camera {@link #HIGH} up, then
     * with light blocks of level 1 on the floor, seen from the floor.
     */
    private static float[][] gains(ClientGameTestContext context, TestSingleplayerContext world) {
        int floor = Stage.FLOOR + 1;
        int[][] setups = {{floor, 0}, {floor, 15}, {HIGH, 0}, {HIGH, 15}, {floor, 1}};
        float[][] frames = new float[setups.length][];
        for (int setup = 0; setup < setups.length; setup++) {
            int height = setups[setup][0];
            int level = setups[setup][1];
            world.getServer().runCommand("tp @a 0.5 " + (height == HIGH ? height - 1 : height) + " 0.5 0 0");
            String lights = "fill -" + LIT_REACH + " " + height + " -" + LIT_REACH + " " + LIT_REACH + " "
                + height + " " + LIT_REACH;
            if (level > 0) {
                world.getServer().runCommand(lights + " minecraft:light[level=" + level + "] replace minecraft:air");
            }
            Worlds.waitForChunks(world);
            context.waitTicks(20);
            frames[setup] = averaged(context);
            if (level > 0) world.getServer().runCommand(lights + " minecraft:air replace minecraft:light");
        }
        return frames;
    }

    /** The scene light of the middle half of the frame, each channel averaged over {@link #FRAMES} frames. */
    private static float[] averaged(ClientGameTestContext context) {
        double[] sums = new double[3];
        long pixels = 0;
        for (int frame = 0; frame < FRAMES; frame++) {
            UngradedFrame.Frame drawn = UngradedFrame.next(context);
            for (int down = drawn.height() / 4; down < 3 * drawn.height() / 4; down++) {
                for (int across = drawn.width() / 4; across < 3 * drawn.width() / 4; across++) {
                    float[] scene = drawn.sceneAt(across, down);
                    for (int channel = 0; channel < 3; channel++) sums[channel] += scene[channel];
                    pixels++;
                }
            }
            context.waitTick();
        }
        return new float[] {(float) (sums[0] / pixels), (float) (sums[1] / pixels), (float) (sums[2] / pixels)};
    }

    /**
     * Java's rain texture, each channel decoded by the 2.2 power as the pack decodes a texture, weighed by
     * its alpha: the mean of the texel, then of the texel squared, which the directional light takes.
     */
    private static float[][] rainTexel(net.minecraft.server.packs.resources.Resource rain) {
        try (InputStream stream = rain.open(); NativeImage image = NativeImage.read(stream)) {
            double[][] sums = new double[2][3];
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int argb = image.getPixel(x, y);
                    double alpha = (argb >>> 24) / 255.0;
                    for (int channel = 0; channel < 3; channel++) {
                        double linear = Math.pow(((argb >> (16 - 8 * channel)) & 255) / 255.0, 2.2);
                        sums[0][channel] += alpha * linear;
                        sums[1][channel] += alpha * linear * linear;
                    }
                }
            }
            return new float[][] {
                {(float) sums[0][0], (float) sums[0][1], (float) sums[0][2]},
                {(float) sums[1][0], (float) sums[1][1], (float) sums[1][2]}};
        } catch (IOException unreadable) {
            throw new AssertionError("Java's rain texture could not be read.", unreadable);
        }
    }
}
