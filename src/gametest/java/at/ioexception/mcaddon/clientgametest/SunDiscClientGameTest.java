package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * Bedbug Vibrant draws Bedrock's sun while the sky scattering paints the sky: a disc whose core spans
 * 7.15 degrees, where Java's spans 8.58, so it is lit 3.2 degrees from its middle and not 3.95 degrees
 * from it, which Java's disc still covers. The camera stands under the noon sun and looks those angles
 * off it to the north.
 */
public final class SunDiscClientGameTest implements FabricClientGameTest {
    /** The least channel of a pixel the disc covers: the disc is far brighter than the frame shows. */
    private static final int DISC = 240;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tick freeze");
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true);
            });
            Vec3 eye = context.computeOnClient(client -> client.player.getEyePosition());
            int inside = shaders.pixelAt(offTheSun(eye, 3.2));
            int edge = shaders.pixelAt(offTheSun(eye, 3.95));
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("tick unfreeze");

            Assert.that(least(inside) >= DISC, () -> "3.2 degrees off the noon sun the frame is "
                + Integer.toHexString(inside & 0xFFFFFF) + ", outside the disc.");
            Assert.that(least(edge) < DISC, () -> "3.95 degrees off the noon sun the frame is "
                + Integer.toHexString(edge & 0xFFFFFF) + ", inside a disc wider than Bedrock's.");
        }
    }

    /** A point straight up from `eye`, turned `degrees` toward the north. */
    private static Vec3 offTheSun(Vec3 eye, double degrees) {
        double angle = Math.toRadians(degrees);
        return eye.add(0, 100 * Math.cos(angle), -100 * Math.sin(angle));
    }

    private static int least(int pixel) {
        return Math.min(pixel >> 16 & 0xFF, Math.min(pixel >> 8 & 0xFF, pixel & 0xFF));
    }
}
