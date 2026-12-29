package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.CloudLight;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.CloudGrid;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A cloud's underside seen 75 degrees up at noon under Bedbug Vibrant with Sun Shadows on is lit as
 * Bedrock lights it ({@link CloudLight}): the sky's ambient light on the underside's shade of 0.749 of
 * the cloud colour, and the directional light scattered forward through the slab's four blocks and
 * wrapped round from the top, under the test pack's sun. The pack hands the cloud to the grade at its
 * own lux, so the forward lobe straight under the sun is not held to white. The frame is exposed and
 * tone mapped by the colour grade, which keeps a pixel's channels in proportion, so the underside's
 * green and blue over its red are what is asserted. The camera walks along a row of cloud cells,
 * twelve blocks apart and each on a barrier of its own, until it stands under a cloud.
 *
 * It then walks on until a cloud fills the view 35 degrees up, about 125 blocks off, past the test's
 * render distance of 80 blocks. Java's cloud pipeline writes depth, and a cloud that far took Java's
 * render distance fog and was drawn as the sky, where Bedrock draws its clouds out to its cloud fog.
 */
public final class CloudClientGameTest implements FabricClientGameTest {
    private static final int CELL = (int) CloudGrid.CELL;
    private static final int REACH = 20;
    /** Where the camera looks: 75 degrees up toward the north, away from the noon sun, onto an underside. */
    private static final float[] VIEW = {0, (float) Math.sin(Math.toRadians(75)),
        (float) -Math.cos(Math.toRadians(75))};
    /** 35 degrees up toward the north, onto a cloud past the render distance. */
    private static final float[] FAR_VIEW = {0, (float) Math.sin(Math.toRadians(35)),
        (float) -Math.cos(Math.toRadians(35))};
    private static final int CELLS = 40;
    private static final double SHARE = 0.03;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tick freeze");
            CloudStatus clouds = context.computeOnClient(client -> client.options.cloudStatus().get());
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                client.options.cloudStatus().set(CloudStatus.FANCY);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
            });

            Vec3 overhead = underACloud(context, world, VIEW);
            int pixel = shaders.pixelAt(overhead);
            Assert.that(cloudy(pixel), () -> "the sky where the camera looks is "
                + Integer.toHexString(pixel & 0xFFFFFF) + " once the frame settled, not a cloud.");
            Vector3f seen = linear(pixel);
            Vector3f wanted = underside(context);
            Assert.near(seen.y / seen.x, wanted.y / wanted.x, wanted.y / wanted.x * SHARE,
                "the green over the red of a cloud's underside 75 degrees up at noon (seen " + seen
                    + ", wanted " + wanted + ")");
            Assert.near(seen.z / seen.x, wanted.z / wanted.x, wanted.z / wanted.x * SHARE,
                "the blue over the red of a cloud's underside 75 degrees up at noon (seen " + seen + ")");
            Vec3 far = underACloud(context, world, FAR_VIEW);
            int farPixel = shaders.pixelAt(far);
            Assert.that(cloudy(farPixel), () -> "the sky 35 degrees up, past the render distance, is "
                + Integer.toHexString(farPixel & 0xFFFFFF) + " once the frame settled, not a cloud.");

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                client.options.cloudStatus().set(clouds);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("tick unfreeze");
        }
    }

    /**
     * Walks the player along the row of cells until, looking along `view`, the middle of the view and
     * four points 20 pixels round it are all a cloud, which is far less blue over its red than the noon
     * sky, so the middle lies well inside an underside, and answers the point the camera then looks at.
     */
    private static Vec3 underACloud(ClientGameTestContext context, TestSingleplayerContext world,
        float[] view) {
        for (int cell = 0; cell < CELLS; cell++) {
            int x = cell * CELL;
            world.getServer().runCommand("setblock " + x + " " + Stage.FLOOR + " 0 minecraft:barrier");
            world.getServer().runCommand("tp @p " + (x + 0.5) + " " + (Stage.FLOOR + 1) + " 0.5");
            context.waitTicks(5);
            Vec3 up = context.computeOnClient(client -> client.player.getEyePosition())
                .add(view[0] * 50, view[1] * 50, view[2] * 50);
            Stage.lookAt(context, up);
            context.waitTicks(5);
            if (inside(context)) {
                context.waitTicks(20);
                if (inside(context)) return up;
            }
        }
        throw new AssertionError("no cloud overhead along " + CELLS + " cells.");
    }

    private static boolean cloudy(int pixel) {
        Vector3f linear = linear(pixel);
        return linear.z < 1.5f * linear.x;
    }

    /** The underside where the camera looks, as `gbuffers_clouds` lights it, in linear light. */
    private static Vector3f underside(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            int tick = (int) Math.floorMod(Platform.dayTime(client.level), 24000L);
            float sunAngle = CameraSkyLight.sunAngle();
            Vector3f fullSky = CameraSkyLight.lighting(PlatformRender.mainCamera(client), 1).directional();
            float[] down = {0, -1, 0};
            float shade = CloudLight.shade(down);
            float[] colour = CloudLight.colour(tick, 0, 0);
            float[] face = {colour[0] * shade, colour[1] * shade, colour[2] * shade};
            Vector3f light = SurfaceLight.lightDirection(sunAngle);
            float[] from = {0, CloudLight.BOTTOM, 0};
            float thickness = CloudLight.throughSlab(from, VIEW);
            float[] middle = {VIEW[0] * thickness / 2, CloudLight.BOTTOM + VIEW[1] * thickness / 2,
                VIEW[2] * thickness / 2};
            float lightDepth = CloudLight.throughSlab(middle, new float[] {light.x, light.y, light.z});
            float[] toEye = {-VIEW[0], -VIEW[1], -VIEW[2]};
            float[] direct = CloudLight.direct(face, down, toEye, new float[] {light.x, light.y, light.z},
                new float[] {fullSky.x * 100, fullSky.y * 100, fullSky.z * 100}, thickness, lightDepth);
            Vector3f ambient = CameraSkyLight.ambient().diffuse(1, new Vector3f());
            return new Vector3f(face[0], face[1], face[2]).mul(ambient)
                .add(new Vector3f(direct[0], direct[1], direct[2]).mul(SurfaceLight.PER_LUX));
        });
    }

    private static Vector3f linear(int pixel) {
        return new Vector3f(SurfaceLight.linear((pixel >> 16 & 0xFF) / 255f),
            SurfaceLight.linear((pixel >> 8 & 0xFF) / 255f), SurfaceLight.linear((pixel & 0xFF) / 255f));
    }

    private static boolean inside(ClientGameTestContext context) {
        AtomicBoolean all = new AtomicBoolean();
        AtomicBoolean read = new AtomicBoolean();
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                int x = image.getWidth() / 2;
                int y = image.getHeight() / 2;
                all.set(cloudy(image.getPixel(x, y)) && cloudy(image.getPixel(x - REACH, y))
                    && cloudy(image.getPixel(x + REACH, y)) && cloudy(image.getPixel(x, y - REACH))
                    && cloudy(image.getPixel(x, y + REACH)));
            }
            read.set(true);
        }));
        context.waitFor(client -> read.get());
        return all.get();
    }
}
