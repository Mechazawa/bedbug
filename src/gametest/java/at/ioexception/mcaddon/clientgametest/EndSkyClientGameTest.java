package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.clientgametest.mixin.EndFlashAccessor;
import at.ioexception.mcaddon.platform.PlatformRender;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Bedbug Vibrant draws Bedrock's End sky, lit by the End flash.
 *
 * The test pack ships `minecraft:end_atmospherics`, a zenith of (30, 20, 50) and a rayleigh strength of
 * 40, and `minecraft:end_lighting`, a flash of 6 lux. With Sky Scattering on, the player in the End
 * looks straight up, 300 blocks off the main island, where nothing stands overhead and the dragon fight
 * lays no boss fog, under which Java draws no sky. Between flashes the sky there is the zenith colour
 * in linear light times the End sky texture, so its mean over a patch is about the zenith colour times
 * the texture's mean, channel by channel. With the flash held at Java's brightest, 60 degrees up, the
 * rayleigh term lights the zenith by `40 / (4 pi) x 0.75 (1 + cos^2) x lux`, the lux being Bedrock's
 * waveform halfway through the flash times the 6 lux, whole as no dragon is alive in this End, and
 * every pixel of the patch takes that many times its light between flashes, whatever the texture holds
 * there. Java draws its own flash
 * quad over that patch, which Bedrock does not draw.
 *
 * The flash is also the directional light of the End's surfaces, shadowed by the shadow map, which Iris
 * turns to the flash. With Sun Shadows on, a spectator looks straight down at a white concrete floor 10
 * blocks below, first at a point the shadow of a stone slab two blocks up falls on from the flash's side
 * (south, 60 degrees up) and then at a point in the open, each with the flash held off and at its peak.
 * In the open the flash adds the albedo times its colour times its 6 lux times the cosine over pi, the
 * diffuse term Bedrock's deferred shading gives a rough surface; in the shadow it adds nothing. A light
 * of a third of that, which Bedrock throws only while the ender dragon is alive, fails both readings.
 */
public final class EndSkyClientGameTest implements FabricClientGameTest {
    private static final int[] ZENITH = {30, 20, 50};
    private static final float RAYLEIGH = 40;
    private static final float FLASH_LUX = 6;
    /** How far above the horizon the flash stands, in degrees. */
    private static final float FLASH_UP = 60;
    private static final int PATCH = 20;
    private static final float RATIO_TOLERANCE = 0.06f;
    private static final float MEAN_TOLERANCE = 0.35f;
    private static final int PATIENCE = 600;
    /** Iris builds the End's pipeline again once the client stands there. */
    private static final int SETTLE = 40;
    /** The flash colour the test pack's End lighting states. */
    private static final int[] FLASH_COLOUR = {80, 200, 120};
    /** Where the floor's top lies, and the two points of it read: one the slab shades, one in the open. */
    private static final double FLOOR = 100;
    private static final Vec3 SHADED = new Vec3(300.5, FLOOR, 303);
    private static final Vec3 OPEN = new Vec3(300.5, FLOOR, 297.5);
    private static final int FLOOR_PATCH = 6;
    private static final float FLOOR_TOLERANCE = 0.15f;
    /** How much of the open floor's gain the shaded floor may take. */
    private static final float SHADED_SHARE = 0.1f;

    private static volatile boolean held;

    /** Whether the End flash stands where this test set it. */
    public static boolean holdsFlash() {
        return held;
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        // The End sky between flashes holds a few thousandths of scene light, under a step of the eight
        // bit frame 26.1.2 hands on.
        if (!VibrantShaders.available() || !VibrantShaders.SCENE_LIGHT_PAST_ONE) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            world.getServer().runCommand("gamemode creative @a");
            world.getServer().runCommand("execute in minecraft:the_end run forceload add 288 288 312 312");
            world.getServer().runCommand(
                "execute in minecraft:the_end run fill 298 99 298 302 99 302 minecraft:obsidian");
            world.getServer().runCommand("execute in minecraft:the_end run tp @a 300.5 100 300.5 0 -90");
            Worlds.waitForClient(context, client -> client.level.endFlashState() != null
                    && client.level.getBiome(client.getCameraEntity().blockPosition()).is(Biomes.THE_END), PATIENCE,
                () -> "the player was sent to the End and the client has no End flash or no End biome under it.");
            Worlds.waitForClient(context, client -> Worlds.screen(client) == null, PATIENCE,
                () -> "the screen shown while the End loads never closed.");
            world.getServer().runCommand("execute in minecraft:the_end run tp @a 300.5 100 300.5 0 -90");
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.PBR, true);
                VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true);
            });
            held = true;
            context.runOnClient(client -> flash(client, 0));
            context.waitTicks(SETTLE);
            float[][] dark = patch(UngradedFrame.next(context), PATCH);
            context.runOnClient(client -> flash(client, 1));
            context.waitTicks(SETTLE);
            float[][] lit = patch(UngradedFrame.next(context), PATCH);
            float[][] floor = floor(context, world);
            held = false;
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false);
                VibrantParts.set(VibrantVisuals.PBR, false);
                PlatformRender.hideHud(client, false);
            });

            float[] texture = context.computeOnClient(client ->
                meanTexture(client, "textures/environment/end_sky.png"));
            for (int channel = 0; channel < 3; channel++) {
                float zenith = (float) Math.pow(ZENITH[channel] / 255.0, 2.2);
                float wanted = zenith * texture[channel];
                float mean = mean(dark[channel]);
                int shown = channel;
                Assert.that(Math.abs(mean / wanted - 1) <= MEAN_TOLERANCE, () -> "channel " + shown + " of the End sky"
                    + " overhead between flashes is " + mean + " in scene light, where the zenith colour times the"
                    + " End sky texture's mean is " + wanted + ".");
            }

            float cosine = (float) Math.sin(Math.toRadians(FLASH_UP));
            float lux = LightingDefinition.Flash.waveform(0.5f) * FLASH_LUX;
            float ratio = (float) (RAYLEIGH / (4 * Math.PI) * 0.75 * (1 + cosine * cosine) * lux);
            for (int channel = 0; channel < 3; channel++) {
                float measured = mean(lit[channel]) / mean(dark[channel]);
                int shown = channel;
                Assert.that(Math.abs(measured / ratio - 1) <= RATIO_TOLERANCE, () -> "channel " + shown + " of the"
                    + " End sky overhead during a flash 60 degrees up is " + measured + " times its light between"
                    + " flashes, where the rayleigh term lights it " + ratio + " times.");
            }

            float[] albedo = context.computeOnClient(client ->
                meanTexture(client, "textures/block/white_concrete.png"));
            float peakLux = LightingDefinition.Flash.waveform(LightingDefinition.Flash.PEAK) * FLASH_LUX;
            float facing = (float) Math.sin(Math.toRadians(FLASH_UP));
            for (int channel = 0; channel < 3; channel++) {
                float shadedGain = floor[1][channel] - floor[0][channel];
                float openGain = floor[3][channel] - floor[2][channel];
                float wanted = (float) (albedo[channel] * FLASH_COLOUR[channel] / 255f * peakLux * facing / Math.PI);
                int shown = channel;
                Assert.that(Math.abs(openGain / wanted - 1) <= FLOOR_TOLERANCE, () -> "channel " + shown + " of the"
                    + " open End floor gains " + openGain + " lux from the flash at its peak, where its diffuse term"
                    + " gives " + wanted + ".");
                Assert.that(shadedGain <= SHADED_SHARE * openGain, () -> "channel " + shown + " of the End floor in"
                    + " the shadow the flash casts gains " + shadedGain + " lux from the flash, where the open floor"
                    + " gains " + openGain + ".");
            }
        }
    }

    /**
     * The mean scene light of the shaded floor point with the flash off and at its peak, then of the open
     * point the same way.
     */
    private static float[][] floor(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand(
            "execute in minecraft:the_end run fill 292 99 292 308 99 308 minecraft:white_concrete");
        world.getServer().runCommand("execute in minecraft:the_end run fill 299 102 304 301 102 306 minecraft:stone");
        world.getServer().runCommand("gamemode spectator @a");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        // Java's flash rises through its peak while its intensity reaches sin(pi x the peak's share).
        float peak = (float) Math.sin(Math.PI * LightingDefinition.Flash.PEAK);
        float[][] read = new float[4][];
        Vec3[] points = {SHADED, OPEN};
        for (int point = 0; point < points.length; point++) {
            Vec3 under = points[point];
            world.getServer().runCommand("execute in minecraft:the_end run tp @a " + under.x + " " + (FLOOR + 10)
                + " " + under.z + " 0 90");
            Worlds.waitForClient(context, client -> client.player.position().distanceToSqr(under.x, FLOOR + 10,
                under.z) < 0.01, PATIENCE, () -> "the spectator never stood over the End floor at " + under + ".");
            for (int lit = 0; lit < 2; lit++) {
                float intensity = lit * peak;
                context.runOnClient(client -> flash(client, intensity));
                context.waitTicks(SETTLE);
                float[][] channels = patch(UngradedFrame.next(context), FLOOR_PATCH);
                read[point * 2 + lit] = new float[] {mean(channels[0]), mean(channels[1]), mean(channels[2])};
            }
        }
        return read;
    }

    /** Holds the End flash at `intensity` of Java's, 60 degrees above the southern horizon. */
    private static void flash(Minecraft client, float intensity) {
        EndFlashAccessor flash = (EndFlashAccessor) client.level.endFlashState();
        flash.mcaddon$setIntensity(intensity);
        flash.mcaddon$setOldIntensity(intensity);
        flash.mcaddon$setXAngle(-FLASH_UP);
        flash.mcaddon$setYAngle(0);
    }

    /** Each channel's scene light across a square `size` pixels wide in the middle of the frame. */
    private static float[][] patch(UngradedFrame.Frame frame, int size) {
        float[][] channels = new float[3][size * size];
        for (int down = 0; down < size; down++) {
            for (int across = 0; across < size; across++) {
                float[] scene = frame.sceneAt(frame.width() / 2 - size / 2 + across,
                    frame.height() / 2 - size / 2 + down);
                for (int channel = 0; channel < 3; channel++) channels[channel][down * size + across] = scene[channel];
            }
        }
        return channels;
    }

    private static float mean(float[] values) {
        double sum = 0;
        for (float value : values) sum += value;
        return (float) (sum / values.length);
    }

    /** The mean of a texture's texels in linear light, channel by channel. */
    private static float[] meanTexture(Minecraft client, String path) {
        Identifier texture = Identifier.withDefaultNamespace(path);
        try (InputStream in = client.getResourceManager().open(texture);
             NativeImage image = NativeImage.read(in)) {
            double[] sums = new double[3];
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int argb = image.getPixel(x, y);
                    for (int channel = 0; channel < 3; channel++) {
                        sums[channel] += Math.pow((argb >> (16 - 8 * channel) & 0xFF) / 255.0, 2.2);
                    }
                }
            }
            float texels = image.getWidth() * image.getHeight();
            return new float[] {(float) sums[0] / texels, (float) sums[1] / texels, (float) sums[2] / texels};
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }
}
