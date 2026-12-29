package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.bedrock.fog.Volumetric;
import at.ioexception.mcaddon.bedrock.grading.AutoExposure;
import at.ioexception.mcaddon.bedrock.grading.ToneMapper;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector3f;

/**
 * Under Bedbug Vibrant with PBR on, the pack lights a surface by its sun at {@link SurfaceLight#DIRECT}
 * of Java's sky light, and the volumetric air takes the same share of its sun and its ambient light,
 * so the air keeps Bedrock's ratio to the surfaces behind it.
 *
 * The player looks south at noon at a wall of black concrete 29.5 blocks off. The wall's pixel is read
 * before the colour grade exposes the frame ({@link UngradedFrame}), once with the air off, once through
 * the plains' air, which no fog states, and once through `tp:haze` pushed over it. Each has to be the
 * first seen through the air as `Volumetric.Volume.shade` works it out with both lights at that share.
 * The plains take Bedrock's fallback haze of 0.001 a block, which with no coefficients added nothing.
 * Lit at Java's whole sky light, `tp:haze` added a quarter more than that. With the easing on, the
 * drawn air then follows the air in force a hundredth of the way a frame.
 *
 * Then the player looks 60 degrees up, and the sky is seen through the air to the volume's far end,
 * the centre of its last depth slice, as Bedrock's deferred pass lays the volume over a sky pixel, less
 * the air the edge of the render distance takes away. Under `tp:near`, whose distance fog ends 40
 * blocks off, the air past that is gone, as Bedrock's `PopulateVolume` takes it away, and the sky
 * moves at most four fifths as far from the clear sky as under the edge of the render distance alone.
 */
public final class PackAirClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    private static final int WALL = 30;
    /** How far the light the air adds may miss, as a share of that light. */
    private static final float SHARE_TOLERANCE = 0.08f;
    private static final float HAZE_DENSITY = 0.2f;
    private static final float FALLBACK_DENSITY = 0.05f;

    @Override
    public void runTest(ClientGameTestContext context) {
        // The air adds a few thousandths of linear light to a black wall, under a step of the eight bit
        // frame 26.1.2 hands on.
        if (!VibrantShaders.available() || !VibrantShaders.SCENE_LIGHT_PAST_ONE) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("fill -6 112 " + WALL + " 6 132 " + WALL + " minecraft:black_concrete");
            world.getServer().runCommand("fillbiome -12 108 -12 12 136 40 minecraft:plains");
            world.getServer().runCommand("time set noon");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
            Worlds.waitForChunks(world);
            context.waitTicks(10);

            float[] clear = lit(UngradedFrame.middle(context));
            if (clear.length == 0) return;
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true));
            context.waitTicks(10);
            float[] fallback = lit(UngradedFrame.middle(context));
            assertAdds(clear, fallback, context.computeOnClient(client -> wall(client, clear)),
                "the fallback air of the plains, which no fog states");

            world.getServer().runCommand("bedrock fog @a push tp:haze haze");
            Worlds.waitForClient(context, client -> ClientSession.current().fog() != null, PATIENCE,
                () -> "the pushed tp:haze never reached the client.");
            context.waitTicks(10);
            float[] hazy = lit(UngradedFrame.middle(context));
            assertAdds(clear, hazy, context.computeOnClient(client -> wall(client, clear)), "tp:haze");

            eases(context, world);

            world.getServer().runCommand("bedrock fog @a push tp:haze haze");
            Worlds.waitForClient(context, client -> ClientSession.current().fog() != null, PATIENCE,
                () -> "the pushed tp:haze never reached the client.");
            world.getServer().runCommand("tp @a ~ ~ ~ 0 -60");
            context.waitTicks(10);
            float[] hazySky = lit(UngradedFrame.middle(context));
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false));
            context.waitTicks(10);
            float[] clearSky = lit(UngradedFrame.middle(context));
            assertSky(hazySky, clearSky, context.computeOnClient(client -> sky(client, clearSky)),
                "tp:haze, seen to the volume's far end or the edge of the render distance");

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true));
            world.getServer().runCommand("bedrock fog @a push tp:near near");
            Worlds.waitForClient(context, client -> PlayerFog.painted() != null && PlayerFog.painted().end() < 41,
                PATIENCE, () -> "the pushed tp:near never painted the client's fog.");
            context.waitTicks(10);
            float[] nearSky = lit(UngradedFrame.middle(context));
            assertSky(nearSky, clearSky, context.computeOnClient(client -> sky(client, clearSky)),
                "tp:haze under tp:near, whose fog ends 40 blocks off");
            world.getServer().runCommand("bedrock fog @a pop near");
            world.getServer().runCommand("bedrock fog @a pop haze");
            context.runOnClient(client -> PlatformRender.hideHud(client, false));

            for (int channel = 0; channel < 3; channel++) {
                float faded = Math.abs(nearSky[channel] - clearSky[channel]);
                float whole = Math.abs(hazySky[channel] - clearSky[channel]);
                int index = channel;
                Assert.that(faded < whole * 0.8f, () -> "channel " + index + " of the sky through tp:haze moves "
                    + faded + " from the clear sky under tp:near and " + whole + " without it, where the fog "
                    + "ending 40 blocks off takes the air past it away.");
            }
        }
    }

    /**
     * The sky 60 degrees up, `clearSky` linear, as {@link Volumetric.Volume#shade} sees it through the air
     * in force to the volume's far end, both lights at the surfaces' share, the air taken away by the
     * distance fog the pack draws.
     */
    private static Vector3f sky(Minecraft client, float[] clearSky) {
        Camera camera = PlatformRender.mainCamera(client);
        Volumetric.Volume air = PlayerFog.air(client.level, camera.blockPosition());
        float sunAngle = camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE, 1);
        float up = (float) Math.toRadians(60);
        Vector3f way = new Vector3f(0, (float) Math.sin(up), (float) Math.cos(up));
        return air.shade(new Vector3f(clearSky[0], clearSky[1], clearSky[2]), (float) PlatformRender.cameraPosition().y,
            way.y, Volumetric.Volume.REACH, Volumetric.Volume.REACH, way.dot(SurfaceLight.lightDirection(sunAngle)),
            CameraSkyLight.directional(camera, 1).mul(SurfaceLight.DIRECT),
            CameraSkyLight.airAmbient(client.level, camera).mul(SurfaceLight.DIRECT), fade());
    }

    private static Volumetric.DistanceFade fade() {
        return Volumetric.DistanceFade.of(PlayerFog.painted(), PlayerFog.renderDistanceBlocks());
    }

    private static void assertSky(float[] found, float[] clearSky, Vector3f wanted, String air) {
        float[] wantedChannels = {wanted.x, wanted.y, wanted.z};
        for (int channel = 0; channel < 3; channel++) {
            float seen = found[channel];
            float expected = wantedChannels[channel];
            int index = channel;
            Assert.that(Math.abs(seen - expected) <= SHARE_TOLERANCE * Math.abs(expected), () -> "channel "
                + index + " of the sky 60 degrees up is " + seen + " in linear light through " + air + ", where "
                + "the sky " + clearSky[index] + " seen through that air is " + expected + ".");
        }
    }

    /**
     * With the easing on, popping `tp:haze` moves the drawn air from its density of 0.2 toward the
     * fallback's 0.05 a hundredth of the way each drawn frame, so what is left of the way is 0.99 to the
     * power of a whole number of frames, and it shrinks as frames are drawn.
     */
    private static void eases(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> PlayerFog.easing(true));
        world.getServer().runCommand("bedrock fog @a pop haze");
        Worlds.waitForClient(context, client -> ClientSession.current().fog() == null, PATIENCE,
            () -> "tp:haze was popped and the client kept it.");
        float first = context.computeOnClient(client -> PlayerFog.easedAir().density().maxDensity());
        context.waitTicks(20);
        float later = context.computeOnClient(client -> PlayerFog.easedAir().density().maxDensity());
        context.runOnClient(client -> PlayerFog.easing(false));

        float firstFrames = framesEased(first);
        float laterFrames = framesEased(later);
        Assert.that(firstFrames > -0.05f && laterFrames > firstFrames + 0.5f, () -> "the drawn air's density is "
            + first + " as tp:haze is popped and " + later + " a second later, where it eases from 0.2 toward 0.05"
            + " a hundredth of the way a frame.");
        Assert.near(firstFrames, Math.round(firstFrames), 0.05,
            "the frames the drawn air eased by as tp:haze was popped, a whole number");
        Assert.near(laterFrames, Math.round(laterFrames), 0.05,
            "the frames the drawn air eased by a second after tp:haze was popped, a whole number");
    }

    /** How many frames of a hundredth of the way each leave the density from 0.2 to 0.05 at `density`. */
    private static float framesEased(float density) {
        return (float) (Math.log((density - FALLBACK_DENSITY) / (HAZE_DENSITY - FALLBACK_DENSITY)) / Math.log(0.99));
    }

    /**
     * The black wall as {@link Volumetric.Volume#shade} sees it through the air in force, both lights at
     * the surfaces' share.
     */
    private static Vector3f wall(Minecraft client, float[] clear) {
        Camera camera = PlatformRender.mainCamera(client);
        Volumetric.Volume air = PlayerFog.air(client.level, camera.blockPosition());
        float eye = (float) PlatformRender.cameraPosition().y;
        float distance = WALL - (float) PlatformRender.cameraPosition().z;
        float sunAngle = camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE, 1);
        Vector3f directional = CameraSkyLight.directional(camera, 1).mul(SurfaceLight.DIRECT);
        Vector3f ambient = CameraSkyLight.airAmbient(client.level, camera).mul(SurfaceLight.DIRECT);
        return air.shade(new Vector3f(clear[0], clear[1], clear[2]), eye, 0, distance, distance,
            SurfaceLight.lightDirection(sunAngle).z, directional, ambient, fade());
    }

    private static void assertAdds(float[] clear, float[] hazy, Vector3f wanted, String air) {
        float[] wantedChannels = {wanted.x, wanted.y, wanted.z};
        for (int channel = 0; channel < 3; channel++) {
            float added = hazy[channel] - clear[channel];
            float expected = wantedChannels[channel] - clear[channel];
            int index = channel;
            Assert.that(Math.abs(added - expected) <= SHARE_TOLERANCE * Math.abs(expected), () -> "channel "
                + index + " of the black wall gains " + added + " in linear light through " + air + " under the "
                + "pack, where the air lit at the surfaces' share of the light adds " + expected + ".");
        }
    }

    /**
     * The light the pack lit a pixel with, linear. PBR under the pack exposes the frame through `generic`,
     * so the pack hands its light on as the scene light `generic` shows at the reference exposure, a lux
     * being {@link SurfaceLight#PER_LUX} of the lit light, in sRGB.
     */
    private static float[] lit(float[] shown) {
        float[] decoded = {Srgb.decode(shown[0]), Srgb.decode(shown[1]), Srgb.decode(shown[2])};
        float[] scene = ToneMapper.unmapGeneric(decoded);
        float perScene = SurfaceLight.PER_LUX / AutoExposure.REFERENCE;
        return new float[] {scene[0] * perScene, scene[1] * perScene, scene[2] * perScene};
    }
}
