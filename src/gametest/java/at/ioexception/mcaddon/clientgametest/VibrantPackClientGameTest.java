package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.MadeImages;
import at.ioexception.mcaddon.client.render.ShadowTexels;
import at.ioexception.mcaddon.client.render.StateSlot;
import at.ioexception.mcaddon.client.render.VibrantSettings;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.client.render.VibrantState;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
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
             VibrantShaders _ = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.WATER, true));
            context.waitTicks(2);
            int flags = (int) slot(context, StateSlot.PARTS.index());
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.WATER, false));
            Assert.that(flags == 1 << VibrantVisuals.WATER.ordinal(),
                () -> "the state image's options are " + Integer.toBinaryString(flags) + " with only Water on.");

            // The air's ambient light in linear light, the emissive desaturation, which the test pack
            // states as 0.15, and the ambient terms: the sky ambient's strength, the camera's eased sky
            // light, and its white ambient floor at 0.03 lux.
            int airAt = StateSlot.AIR_AMBIENT.index();
            int floorAt = StateSlot.AMBIENT_FLOOR.index();
            int[] read = {airAt, airAt + 1, airAt + 2, StateSlot.EMISSIVE_DESATURATION.index(),
                StateSlot.SKY_STRENGTH.index(), StateSlot.CAMERA_SKY.index(), floorAt, floorAt + 1, floorAt + 2,
                floorAt + 3};
            float[][] slots = context.computeOnClient(client -> {
                int[] state = MadeImages.pixels(VibrantState.STATE).getPixelsABGR();
                Vector3f air = CameraSkyLight.airAmbient(client.level, PlatformRender.mainCamera(client));
                SurfaceLight.Ambient ambient = CameraSkyLight.ambient();
                float[] found = new float[read.length];
                for (int index = 0; index < read.length; index++) {
                    found[index] = Float.intBitsToFloat(state[read[index]]);
                }
                return new float[][] {found, {air.x, air.y, air.z,
                    VibrantSettings.active().sky().wholeWorld().emissiveDesaturation(), ambient.skyStrength(),
                    ambient.cameraSky(), ambient.floorColour().x, ambient.floorColour().y, ambient.floorColour().z,
                    ambient.floorLux()}};
            });
            for (int index = 0; index < read.length; index++) {
                Assert.near(slots[0][index], slots[1][index], 0.01f * Math.max(1, Math.abs(slots[1][index])),
                    "state slot " + read[index] + " of the state image");
            }
            Assert.near(slots[1][9], 0.03f, 1e-6f, "the test pack's ambient illuminance");

            // The shadow texels are the test pack's 32, and the player's Blocky Shadow Detail once it
            // overrides the pack's.
            context.runOnClient(client -> ShadowTexels.OPTION.set(ShadowTexels.SIXTY_FOUR));
            context.waitTicks(2);
            float packs = slot(context, StateSlot.SHADOW_TEXELS.index());
            context.runOnClient(client -> ShadowTexels.OVERRIDE.set(true));
            context.waitTicks(2);
            float chosen = slot(context, StateSlot.SHADOW_TEXELS.index());
            context.runOnClient(client -> {
                ShadowTexels.OPTION.set(ShadowTexels.SIXTEEN);
                ShadowTexels.OVERRIDE.set(false);
            });
            Assert.near(packs, 32, 0, "the shadow texels with the override off");
            Assert.near(chosen, 64, 0, "the shadow texels with Blocky Shadow Detail at 64 overriding the pack");

            int pixel = centre(context);
            Assert.that((pixel & 0xFFFFFF) != 0, "the frame drawn through " + VibrantPack.NAME + " is black.");
            context.runOnClient(client -> PlatformRender.hideHud(client, false));
        }
    }

    private static float slot(ClientGameTestContext context, int slot) {
        return context.computeOnClient(client ->
            Float.intBitsToFloat(MadeImages.pixels(VibrantState.STATE).getPixelsABGR()[slot]));
    }

    private static int centre(ClientGameTestContext context) {
        AtomicInteger pixel = new AtomicInteger();
        AtomicBoolean read = new AtomicBoolean();
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                pixel.set(image.getPixel(image.getWidth() / 2, image.getHeight() / 2));
            }
            read.set(true);
        }));
        context.waitFor(client -> read.get());
        return pixel.get();
    }
}
