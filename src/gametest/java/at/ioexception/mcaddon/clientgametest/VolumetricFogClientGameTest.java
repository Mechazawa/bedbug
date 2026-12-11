package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.VolumetricFogPass;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import org.joml.Vector3f;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The volumetric air of the fog in force is the air the world is seen through.
 *
 * The player pushes `tp:haze`, whose only block is a volumetric one: air 0.2 dense up to height 100,
 * thinning to nothing at 200, scattering more red than blue. They look south at a wall of black
 * concrete 29.5 blocks off, level with their eyes at 121.62. The middle pixel with the option on has
 * to be the same pixel with it off, dimmed by that much air and lit by what it scatters, added in
 * linear light as Bedrock's volume is integrated before its tone mapper, which is what the pass and
 * `Volumetric.Volume.shade` both have to get right. Java's frame is sRGB, so the pixels are decoded
 * and encoded by the sRGB transfer. The same holds with Fabulous
 * graphics, which draw the translucent layers into targets of their own and compose them into the
 * main one before the pass runs. It holds again through `tp:thin`, which adds so little light to the
 * nearly black wall that the frame decoded by the 2.2 power read it two steps too bright, against
 * the {@link #THIN_TOLERANCE} the sRGB transfer meets.
 *
 * Then the player pushes `tp:thin`, air as thin and grey as Mojang's old growth taiga fog (0.05 dense,
 * scattering 0.04 in every channel), and looks at a wall of grey concrete 8.5 blocks off. Bedrock's air
 * takes a quarter of the sun's lux from the sky, spread over the sphere, so air that thin leaves a near
 * wall as it is. Lit by the sky's whole radiance, the wall took a blue veil.
 */
public final class VolumetricFogClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    /** Two steps of an eight bit channel either way, for the rounding on each side of the pass. */
    private static final int CHANNEL_TOLERANCE = 2;
    /** One step of an eight bit channel, for the light `tp:thin` adds to the black wall. */
    private static final int THIN_TOLERANCE = 1;
    private static final int WALL = 30;
    private static final int NEAR_WALL = 9;
    /** How far a channel of the near wall may move through `tp:thin`, in eight bit steps. */
    private static final int NEAR_TOLERANCE = 3;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("fill -6 112 " + WALL + " 6 132 " + WALL + " minecraft:black_concrete");
            world.getServer().runCommand("fillbiome -12 108 -12 12 136 40 minecraft:plains");
            world.getServer().runCommand("bedrock fog @a push tp:haze haze");
            context.runOnClient(client -> Platform.hideHud(client, true));
            Worlds.waitForClient(context, client -> PlayerFog.active() != null, PATIENCE,
                () -> "the pushed tp:haze never reached the client.");
            Worlds.waitForChunks(world);

            seenThroughTheAir(context, world, "tp:haze with the default graphics", true, CHANNEL_TOLERANCE);
            Worlds.fabulous(context, true);
            context.waitTicks(10);
            Worlds.waitForChunks(world);
            seenThroughTheAir(context, world, "tp:haze with Fabulous graphics", false, CHANNEL_TOLERANCE);
            Worlds.fabulous(context, false);

            world.getServer().runCommand("bedrock fog @a pop haze");
            world.getServer().runCommand("bedrock fog @a push tp:thin thin");
            Worlds.waitForClient(context, client -> PlayerFog.active() != null
                && "tp:thin".equals(PlayerFog.active().identifier()), PATIENCE,
                () -> "the pushed tp:thin never reached the client.");
            seenThroughTheAir(context, world, "tp:thin", false, THIN_TOLERANCE);
            world.getServer().runCommand("bedrock fog @a pop thin");
            world.getServer().runCommand("fill -6 112 " + NEAR_WALL + " 6 132 " + NEAR_WALL
                + " minecraft:gray_concrete");
            world.getServer().runCommand("bedrock fog @a push tp:thin thin");
            Worlds.waitForClient(context, client -> PlayerFog.active() != null
                && "tp:thin".equals(PlayerFog.active().identifier()), PATIENCE,
                () -> "the pushed tp:thin never reached the client.");
            Worlds.waitForChunks(world);
            aNearWallKeepsItsColour(context, world);
            world.getServer().runCommand("bedrock fog @a pop thin");
            context.runOnClient(client -> Platform.hideHud(client, false));
        }
    }

    private static void seenThroughTheAir(ClientGameTestContext context, TestSingleplayerContext world,
        String seen, boolean haze, int tolerance) {
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false));
        Worlds.waitForClient(context, client -> VolumetricFogPass.last() == null, PATIENCE,
            () -> "with the option off the pass still draws.");
        // A loaded chunk is not yet a drawn one, and a busy client reads the sky behind the wall.
        Worlds.waitForClient(context, client -> client.levelRenderer.hasRenderedAllSections(), PATIENCE,
            () -> "the world around the wall is never all drawn.");
        int off = centre(context, world);

        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true));
        Worlds.waitForClient(context, client -> VolumetricFogPass.last() != null, PATIENCE,
            () -> "with the option on and tp:haze pushed the pass draws nothing.");
        int on = centre(context, world);
        VolumetricFogPass.Frame frame = context.computeOnClient(client -> VolumetricFogPass.last());
        float distance = context.computeOnClient(client -> WALL - (float) Platform.cameraPosition().z);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false));

        Assert.near(frame.eyeHeight(), Stage.FLOOR + 1 + 1.62, 1e-3, "the eye height the pass reads");
        if (haze) {
            // tp:haze scatters (0.2, 0.1, 0.05) and absorbs 0.05 grey: each channel's scattering over its sum.
            Vector3f albedo = frame.volume().coefficients().albedo();
            Assert.near(albedo.x, 0.8, 1e-4, "the haze's red albedo");
            Assert.near(albedo.y, 2 / 3.0, 1e-4, "the haze's green albedo");
            Assert.near(albedo.z, 0.5, 1e-4, "the haze's blue albedo");
        }
        Vector3f clear = new Vector3f(Srgb.decode((off >> 16 & 0xFF) / 255f),
            Srgb.decode((off >> 8 & 0xFF) / 255f), Srgb.decode((off & 0xFF) / 255f));
        Vector3f wanted = frame.volume().shade(clear, frame.eyeHeight(), 0, distance, distance,
            frame.towardLight().z(), frame.directional(), frame.ambient());
        int[] found = {on >> 16 & 0xFF, on >> 8 & 0xFF, on & 0xFF};
        float[] expected = {wanted.x, wanted.y, wanted.z};
        for (int channel = 0; channel < 3; channel++) {
            int target = Math.round(Srgb.encode(Math.clamp(expected[channel], 0, 1)) * 255);
            int channelIndex = channel;
            Assert.that(Math.abs(found[channel] - target) <= tolerance, () -> "through " + seen
                + " channel " + channelIndex + " of the wall " + distance + " blocks off is "
                + found[channelIndex] + " where the air makes " + target + " of the clear " + Integer.toHexString(
                off & 0xFFFFFF) + ", and the frame is " + Integer.toHexString(on & 0xFFFFFF) + ".");
        }
    }

    private static void aNearWallKeepsItsColour(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false));
        Worlds.waitForClient(context, client -> VolumetricFogPass.last() == null, PATIENCE,
            () -> "with the option off the pass still draws.");
        Worlds.waitForClient(context, client -> client.levelRenderer.hasRenderedAllSections(), PATIENCE,
            () -> "the world around the near wall is never all drawn.");
        int off = centre(context, world);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true));
        Worlds.waitForClient(context, client -> VolumetricFogPass.last() != null, PATIENCE,
            () -> "with the option on and tp:thin pushed the pass draws nothing.");
        int on = centre(context, world);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false));

        for (int shift = 16; shift >= 0; shift -= 8) {
            int channel = shift;
            Assert.that(Math.abs((on >> shift & 0xFF) - (off >> shift & 0xFF)) <= NEAR_TOLERANCE, () -> "the grey "
                + "wall 8.5 blocks off is " + Integer.toHexString(off & 0xFFFFFF) + " in clear air and "
                + Integer.toHexString(on & 0xFFFFFF) + " through tp:thin, channel " + (2 - channel / 8)
                + " moved more than " + NEAR_TOLERANCE + " steps.");
        }
    }

    /**
     * The pixel in the middle of the last frame drawn at noon, read out of the main target the way
     * the game's own screenshot key reads it, so no frame is drawn outside the game's own loop.
     */
    private static int centre(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("time set noon");
        context.waitTicks(2);
        AtomicInteger pixel = new AtomicInteger();
        AtomicBoolean read = new AtomicBoolean();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (image) {
                pixel.set(image.getPixel(image.getWidth() / 2, image.getHeight() / 2));
            }
            read.set(true);
        }));
        context.waitFor(client -> read.get());
        return pixel.get();
    }
}
