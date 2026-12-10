package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.CloudLight;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.SurfaceShading;
import at.ioexception.mcaddon.client.render.VibrantSettings;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A cloud's underside seen straight up in the afternoon under Bedbug Vibrant with Sun Shadows on is
 * lit as Bedrock lights it ({@link CloudLight}): the sky's ambient light on the underside's shade of
 * 0.749 of the cloud colour, and the directional light scattered forward through the slab's four
 * blocks and wrapped round from the top, under the test pack's sun. At tick 10500 the sun stands far
 * enough from overhead that no channel of the underside passes white. The frame is exposed and
 * tone mapped by the colour grade, which keeps a pixel's channels in proportion, so the underside's
 * green and blue over its red are what is asserted. The camera walks along a row of cloud cells,
 * twelve blocks apart and each on a barrier of its own, until it stands under a cloud.
 */
public final class CloudClientGameTest implements FabricClientGameTest {
    private static final int CELL = 12;
    private static final int CELLS = 40;
    private static final double SHARE = 0.03;
    /** A render distance whose fog starts past the cloud layer, which is 70 blocks over the stage. */
    private static final int FOGLESS_CHUNKS = 16;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("time set 10500");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tick freeze");
            CloudStatus clouds = context.computeOnClient(client -> client.options.cloudStatus().get());
            int reach = context.computeOnClient(client -> client.options.renderDistance().get());
            context.runOnClient(client -> {
                Platform.hideHud(client, true);
                client.options.renderDistance().set(FOGLESS_CHUNKS);
                client.options.cloudStatus().set(CloudStatus.FANCY);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
            });

            Vec3 overhead = underACloud(context, world);
            int pixel = shaders.pixelAt(overhead);
            Assert.that(cloudy(pixel), () -> "the sky straight up is " + Integer.toHexString(pixel & 0xFFFFFF)
                + " once the frame settled, not a cloud.");
            Vector3f seen = linear(pixel);
            Vector3f wanted = underside(context);
            Assert.near(seen.y / seen.x, wanted.y / wanted.x, wanted.y / wanted.x * SHARE,
                "the green over the red of a cloud's underside straight up in the afternoon (seen " + seen
                    + ", wanted " + wanted + ")");
            Assert.near(seen.z / seen.x, wanted.z / wanted.x, wanted.z / wanted.x * SHARE,
                "the blue over the red of a cloud's underside straight up in the afternoon (seen " + seen + ")");

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                client.options.cloudStatus().set(clouds);
                client.options.renderDistance().set(reach);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("tick unfreeze");
        }
    }

    /**
     * Walks the player along the row of cells until the sky straight up is a cloud, which is far less
     * blue over its red than the noon sky, and answers the point the camera then looks at.
     */
    private static Vec3 underACloud(ClientGameTestContext context, TestSingleplayerContext world) {
        for (int cell = 0; cell < CELLS; cell++) {
            int x = cell * CELL;
            world.getServer().runCommand("setblock " + x + " " + Stage.FLOOR + " 0 minecraft:barrier");
            world.getServer().runCommand("tp @p " + (x + 0.5) + " " + (Stage.FLOOR + 1) + " 0.5");
            context.waitTicks(5);
            Vec3 up = context.computeOnClient(client -> client.player.getEyePosition()).add(0.001, 50, 0);
            Stage.lookAt(context, up);
            context.waitTicks(5);
            if (cloudy(centre(context))) {
                context.waitTicks(20);
                if (cloudy(centre(context))) return up;
            }
        }
        throw new AssertionError("no cloud overhead along " + CELLS + " cells.");
    }

    private static boolean cloudy(int pixel) {
        Vector3f linear = linear(pixel);
        return linear.z < 1.5f * linear.x;
    }

    /** The underside straight up, as `gbuffers_clouds` lights it, in linear light. */
    private static Vector3f underside(ClientGameTestContext context) {
        Vector3f javaSky = SurfaceShadingClientGameTest.fullSky(context);
        return context.computeOnClient(client -> {
            int tick = (int) Math.floorMod(Platform.dayTime(client.level), 24000L);
            float sunAngle = SurfaceShading.sunAngle();
            Vector3f fullSky = VibrantSettings.active().sky().wholeWorld().directional(new Vector3f(javaSky), tick,
                (float) Math.toRadians(sunAngle));
            float[] down = {0, -1, 0};
            float shade = CloudLight.shade(down);
            float[] colour = CloudLight.colour(tick, 0, 0);
            float[] face = {colour[0] * shade, colour[1] * shade, colour[2] * shade};
            Vector3f light = SurfaceLight.lightDirection(sunAngle);
            float[] from = {0, CloudLight.BOTTOM, 0};
            float[] up = {0, 1, 0};
            float thickness = CloudLight.throughSlab(from, up);
            float lightDepth = CloudLight.throughSlab(new float[] {0, CloudLight.BOTTOM + thickness / 2, 0},
                new float[] {light.x, light.y, light.z});
            float[] direct = CloudLight.direct(face, down, down, new float[] {light.x, light.y, light.z},
                new float[] {fullSky.x * 100, fullSky.y * 100, fullSky.z * 100}, thickness, lightDepth);
            Vector3f ambient = CameraSkyLight.ambient().diffuse(fullSky, 1, new Vector3f());
            return new Vector3f(face[0], face[1], face[2]).mul(ambient)
                .add(new Vector3f(direct[0], direct[1], direct[2]).mul(SurfaceLight.PER_LUX));
        });
    }

    private static Vector3f linear(int pixel) {
        return new Vector3f(SurfaceLight.linear((pixel >> 16 & 0xFF) / 255f),
            SurfaceLight.linear((pixel >> 8 & 0xFF) / 255f), SurfaceLight.linear((pixel & 0xFF) / 255f));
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
