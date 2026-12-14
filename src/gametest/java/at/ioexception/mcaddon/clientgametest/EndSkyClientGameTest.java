package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.clientgametest.mixin.EndFlashAccessor;
import at.ioexception.mcaddon.platform.Platform;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biomes;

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
 * waveform halfway through the flash times 6 over Mojang's 3, and every pixel of the patch takes that
 * many times its light between flashes, whatever the texture holds there. Java draws its own flash
 * quad over that patch, which Bedrock does not draw.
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

    private static volatile boolean held;

    /** Whether the End flash stands where this test set it. */
    public static boolean holdsFlash() {
        return held;
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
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
                Platform.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.PBR, true);
                VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true);
            });
            held = true;
            context.runOnClient(client -> flash(client, 0));
            context.waitTicks(SETTLE);
            float[][] dark = patch(UngradedFrame.next(context));
            context.runOnClient(client -> flash(client, 1));
            context.waitTicks(SETTLE);
            float[][] lit = patch(UngradedFrame.next(context));
            held = false;
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false);
                VibrantParts.set(VibrantVisuals.PBR, false);
                Platform.hideHud(client, false);
            });

            float[] texture = context.computeOnClient(EndSkyClientGameTest::meanTexture);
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
            float lux = LightingDefinition.Flash.waveform(0.5f) * FLASH_LUX / LightingDefinition.Flash.MOJANG_LUX;
            float ratio = (float) (RAYLEIGH / (4 * Math.PI) * 0.75 * (1 + cosine * cosine) * lux);
            for (int channel = 0; channel < 3; channel++) {
                float measured = mean(lit[channel]) / mean(dark[channel]);
                int shown = channel;
                Assert.that(Math.abs(measured / ratio - 1) <= RATIO_TOLERANCE, () -> "channel " + shown + " of the"
                    + " End sky overhead during a flash 60 degrees up is " + measured + " times its light between"
                    + " flashes, where the rayleigh term lights it " + ratio + " times.");
            }
        }
    }

    /** Holds the End flash at `intensity` of Java's, 60 degrees above the northern horizon. */
    private static void flash(Minecraft client, float intensity) {
        EndFlashAccessor flash = (EndFlashAccessor) client.level.endFlashState();
        flash.mcaddon$setIntensity(intensity);
        flash.mcaddon$setOldIntensity(intensity);
        flash.mcaddon$setXAngle(-FLASH_UP);
        flash.mcaddon$setYAngle(0);
    }

    /** Each channel's scene light across a square in the middle of the frame. */
    private static float[][] patch(UngradedFrame.Frame frame) {
        float[][] channels = new float[3][PATCH * PATCH];
        for (int down = 0; down < PATCH; down++) {
            for (int across = 0; across < PATCH; across++) {
                float[] scene = frame.sceneAt(frame.width() / 2 - PATCH / 2 + across,
                    frame.height() / 2 - PATCH / 2 + down);
                for (int channel = 0; channel < 3; channel++) channels[channel][down * PATCH + across] = scene[channel];
            }
        }
        return channels;
    }

    private static float mean(float[] values) {
        double sum = 0;
        for (float value : values) sum += value;
        return (float) (sum / values.length);
    }

    /** The mean of the End sky texture's texels in linear light, channel by channel. */
    private static float[] meanTexture(Minecraft client) {
        Identifier texture = Identifier.withDefaultNamespace("textures/environment/end_sky.png");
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
