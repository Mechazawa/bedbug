package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The water is lit where the light is, as Bedrock lights each cell of its volume: by the sun where the
 * sun reaches into the water and by the light of the place.
 *
 * A spectator floats under water in a wide stone room flooded to its roof, in the middle of its width,
 * looking along it at noon. A hole in the roof beside the camera on one side opens the water under it
 * to the sky. The view is read turned the same way to that side and to the other, which passes only
 * under the roof: the water is the test pack's murky `minecraft:default_water`, so either view is
 * all water a few blocks on, and a light the same all over would draw both alike. The view through the
 * water under the hole has to be the brighter. It is read without a shader pack, where the sun is
 * found by walking the blocks toward it, and with Bedbug Vibrant and Sun Shadows on, where the shadow
 * map decides.
 */
public final class WaterLightClientGameTest implements FabricClientGameTest {
    /** In steps of eight bits of luminance. */
    private static final double BRIGHTER = 10;
    private static final int FLOOR = Stage.FLOOR;
    private static final Vec3 EYE = new Vec3(0.5, FLOOR + 5.6, 0.5);

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("fillbiome -20 100 -20 20 150 40 minecraft:plains");
            world.getServer().runCommand("fill -16 " + FLOOR + " -2 16 " + (FLOOR + 10) + " 31 minecraft:stone");
            world.getServer().runCommand("fill -15 " + (FLOOR + 1) + " -1 15 " + (FLOOR + 9) + " 30 minecraft:water");
            world.getServer().runCommand("fill 1 " + (FLOOR + 10) + " 1 3 " + (FLOOR + 10) + " 4 minecraft:air");
            world.getServer().runCommand("tp @a " + EYE.x + " " + (EYE.y - 1.62) + " " + EYE.z);
            context.waitFor(client -> client.player.getEyePosition().distanceTo(EYE) < 1e-3);
            context.runOnClient(client -> {
                Platform.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.WATER, true);
            });
            Worlds.waitForChunks(world);
            context.waitTicks(20);

            compare(context, world, "without a shader pack");
            if (VibrantShaders.available()) {
                try (VibrantShaders shaders = VibrantShaders.choose(context)) {
                    context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
                    context.waitTicks(20);
                    compare(context, world, "with Bedbug Vibrant and Sun Shadows");
                    context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
                }
            }
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.WATER, false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    /** The view turned toward the hole is brighter than the same view turned the other way. */
    private static void compare(ClientGameTestContext context, TestSingleplayerContext world, String how) {
        int lit = centre(context, world, new Vec3(EYE.x + 2, EYE.y, EYE.z + 3));
        int roofed = centre(context, world, new Vec3(EYE.x - 2, EYE.y, EYE.z + 3));
        Assert.that(VibrantShaders.luminance(lit) > VibrantShaders.luminance(roofed) + BRIGHTER,
            () -> how + " the water seen under the hole in the roof is " + Integer.toHexString(lit & 0xFFFFFF)
                + " and the same view turned under the roof " + Integer.toHexString(roofed & 0xFFFFFF) + ".");
    }

    private static int centre(ClientGameTestContext context, TestSingleplayerContext world, Vec3 toward) {
        Stage.lookAt(context, toward);
        world.getServer().runCommand("time set noon");
        context.waitTicks(5);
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
