package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.MadeImages;
import at.ioexception.mcaddon.client.render.SkyScattering;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.VolumetricFogPass;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import org.joml.Vector3f;

import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bedbug Vibrant is in Iris's shader pack folder, loads without an error when chosen, and is fed
 * the player's Vibrant Visuals options through its state image. Without Iris there is nothing to
 * choose and the test asks only that no pack was written.
 */
public final class VibrantPackClientGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        boolean written = Files.isRegularFile(context.computeOnClient(client -> client.gameDirectory.toPath()
            .resolve("shaderpacks").resolve(VibrantPack.NAME).resolve("shaders").resolve("final.fsh")));
        if (!VibrantShaders.available()) {
            Assert.that(!written, "without Iris a shader pack was written all the same.");
            return;
        }
        Assert.that(written, VibrantPack.NAME + " is not in Iris's shader pack folder.");

        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            context.runOnClient(client -> Platform.hideHud(client, true));

            context.runOnClient(client -> VibrantVisuals.WATER.option.set(true));
            context.waitTicks(2);
            int flags = context.computeOnClient(client ->
                (int) Float.intBitsToFloat(MadeImages.pixels(VibrantPack.STATE).getPixelsABGR()[0]));
            context.runOnClient(client -> VibrantVisuals.WATER.option.set(false));
            Assert.that(flags == 1 << VibrantVisuals.WATER.ordinal(),
                () -> "the state image's options are " + Integer.toBinaryString(flags) + " with only Water on.");

            // Slots 38 to 40 hold the air's ambient light in linear light and slot 43 the emissive
            // desaturation, which the test pack states as 0.15, so one slot written over the other shows in
            // either.
            float[][] slots = context.computeOnClient(client -> {
                int[] state = MadeImages.pixels(VibrantPack.STATE).getPixelsABGR();
                Vector3f ambient = VolumetricFogPass.ambient(client.level, Platform.mainCamera(client), 1,
                    SurfaceLight::linear);
                return new float[][] {
                    {Float.intBitsToFloat(state[38]), Float.intBitsToFloat(state[39]), Float.intBitsToFloat(state[40]),
                        Float.intBitsToFloat(state[43])},
                    {ambient.x, ambient.y, ambient.z, SkyScattering.emissiveDesaturation()}};
            });
            for (int slot = 0; slot < 4; slot++) {
                Assert.near(slots[0][slot], slots[1][slot], 0.01f * Math.max(1, Math.abs(slots[1][slot])),
                    "state slot " + (slot < 3 ? 38 + slot : 43) + " of the state image");
            }

            int pixel = centre(context);
            Assert.that((pixel & 0xFFFFFF) != 0, "the frame drawn through " + VibrantPack.NAME + " is black.");
            context.runOnClient(client -> Platform.hideHud(client, false));
        }
    }

    private static int centre(ClientGameTestContext context) {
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
