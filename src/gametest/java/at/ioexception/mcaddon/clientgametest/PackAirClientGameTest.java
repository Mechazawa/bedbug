package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.bedrock.fog.Volumetric;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.VolumetricFogPass;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector3f;

/**
 * Under Bedbug Vibrant with PBR on, the pack lights a surface by its sun at {@link SurfaceLight#DIRECT}
 * of Java's sky light, and the volumetric air takes the same share of its sun and its ambient light,
 * so the air keeps Bedrock's ratio to the surfaces behind it.
 *
 * The player pushes `tp:haze` and looks south at noon at a wall of black concrete 29.5 blocks off. The
 * wall's pixel is read before the colour grade exposes the frame ({@link UngradedFrame}), once with the
 * air off and once with it on, and the second has to be the first seen through the air as
 * `Volumetric.Volume.shade` works it out with both lights at that share. Lit at Java's whole sky light,
 * the air added a quarter more than that.
 */
public final class PackAirClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    private static final int WALL = 30;
    /** How far the light the air adds may miss, as a share of that light. */
    private static final float SHARE_TOLERANCE = 0.08f;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("fill -6 112 " + WALL + " 6 132 " + WALL + " minecraft:black_concrete");
            world.getServer().runCommand("fillbiome -12 108 -12 12 136 40 minecraft:plains");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("bedrock fog @a push tp:haze haze");
            context.runOnClient(client -> Platform.hideHud(client, true));
            Worlds.waitForClient(context, client -> PlayerFog.active() != null, PATIENCE,
                () -> "the pushed tp:haze never reached the client.");
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
            Worlds.waitForChunks(world);
            context.waitTicks(10);

            float[] clear = UngradedFrame.middle(context);
            if (clear.length == 0) return;
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true));
            context.waitTicks(10);
            float[] hazy = UngradedFrame.middle(context);
            Vector3f wanted = context.computeOnClient(client -> {
                Camera camera = Platform.mainCamera(client);
                Volumetric.Volume air = PlayerFog.volumetric(client.level.getBiome(BlockPos.containing(
                    Platform.cameraPosition())), "air");
                float eye = (float) Platform.cameraPosition().y;
                float distance = WALL - (float) Platform.cameraPosition().z;
                float sunAngle = camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE, 1);
                Vector3f directional = CameraSkyLight.directional(camera, 1).mul(SurfaceLight.DIRECT);
                Vector3f ambient = VolumetricFogPass.ambient(client.level, camera, 1).mul(SurfaceLight.DIRECT);
                Vector3f surface = new Vector3f(Srgb.decode(clear[0]), Srgb.decode(clear[1]), Srgb.decode(clear[2]));
                return air.shade(surface, eye, 0, distance, distance, SurfaceLight.lightDirection(sunAngle).z,
                    directional, ambient);
            });
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false));
            world.getServer().runCommand("bedrock fog @a pop haze");
            context.runOnClient(client -> Platform.hideHud(client, false));

            float[] wantedChannels = {wanted.x, wanted.y, wanted.z};
            for (int channel = 0; channel < 3; channel++) {
                float before = Srgb.decode(clear[channel]);
                float added = Srgb.decode(hazy[channel]) - before;
                float expected = wantedChannels[channel] - before;
                int index = channel;
                Assert.that(Math.abs(added - expected) <= SHARE_TOLERANCE * Math.abs(expected), () -> "channel "
                    + index + " of the black wall gains " + added + " in linear light through tp:haze under the "
                    + "pack, where the air lit at the surfaces' share of the light adds " + expected + ".");
            }
        }
    }
}
