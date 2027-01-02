package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.MadeImages;
import at.ioexception.mcaddon.client.render.StateSlot;
import at.ioexception.mcaddon.client.render.VibrantState;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.WaterMedia;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Water in shade under a roof scatters the sky's light by the sky light Bedrock leaves at the camera,
 * which water does not lower: beside an open shaft the camera takes the shaft's light less its
 * distance from it, where Java's own light, a level lower for each block of water, has none left.
 *
 * A spectator floats near the bottom of a stone room flooded 20 blocks deep, under its roof, at noon,
 * once four blocks from a shaft through the roof and once 25 blocks from it, looking along the room
 * away from the shaft each time. The test pack's water hides everything a few blocks on and the sun
 * reaches none of the water ahead, so each view shows only the sky's light the water scatters toward
 * the eye. Java's sky light is nothing at both places. Near the shaft the view has to be the brighter,
 * and its blue over its green has to be that of the water's albedo times the sky's colour under water,
 * the colour that light is scattered in. Both are read before the colour grade (`UngradedFrame`).
 * Far from the shaft the pack is handed Bedrock's underground fog colour: the horizon of the sky under
 * water, (0, 0.8, 0.8), times the test pack's whole-world ambient illuminance of 0.03 lux.
 */
public final class WaterShadeClientGameTest implements FabricClientGameTest {
    private static final int FLOOR = Stage.FLOOR;
    private static final int PATIENCE = 200;
    private static final double EYE_Y = FLOOR + 2.6;
    /** How many times brighter the water seen beside the shaft has to be than far from it. */
    private static final float BRIGHTER = 4;
    /** How far the blue over green of the water beside the shaft may stand from the scattered light's. */
    private static final float HUE_SHARE = 0.1f;
    /** The sky under water's horizon times the test pack's whole-world ambient illuminance, 0.03 lux. */
    private static final float[] UNDERGROUND_FOG = {0, 0.024f, 0.024f};
    /** The water `fog_color` of the test pack's `tp:clear`, its bytes over 255. */
    private static final Vector3f CLEAR_WATER = new Vector3f(0x2A, 0x8C, 0x6A).div(255);

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("fillbiome -8 100 -8 8 150 48 minecraft:plains");
            world.getServer().runCommand("fill -6 " + FLOOR + " -6 6 " + (FLOOR + 22) + " 46 minecraft:stone");
            world.getServer().runCommand("fill -5 " + (FLOOR + 1) + " -5 5 " + (FLOOR + 20) + " 45 minecraft:water");
            world.getServer().runCommand("fill -1 " + (FLOOR + 21) + " -5 1 " + (FLOOR + 22) + " -3 minecraft:air");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.WATER, true);
                VibrantParts.set(VibrantVisuals.PBR, true);
                PlatformRender.hideHud(client, true);
            });

            float[] near = waterAhead(context, world, new Vec3(0.5, EYE_Y, 1.5));
            float[] expected = scattered(context);
            world.getServer().runCommand("bedrock fog @a push tp:clear shade");
            Worlds.waitForClient(context, client -> ClientSession.current().fog() != null, PATIENCE,
                () -> "the pushed tp:clear never reached the client.");
            float[] nearClear = waterAhead(context, world, new Vec3(0.5, EYE_Y, 1.5));
            float[] expectedClear = scattered(context);
            Vector3f skyClear = context.computeOnClient(client -> CameraSkyLight.ambient().skyColour());
            world.getServer().runCommand("bedrock fog @a pop shade");
            float[] far = waterAhead(context, world, new Vec3(0.5, EYE_Y, 22.5));
            float[] underground = undergroundFog(context);

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                VibrantParts.set(VibrantVisuals.WATER, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            for (int channel = 0; channel < 3; channel++) {
                Assert.near(underground[channel], UNDERGROUND_FOG[channel], 1e-5f, "channel " + channel
                    + " of the underground fog colour the pack is handed under water");
            }
            Assert.that(luminance(near) > BRIGHTER * luminance(far), () -> "water in shade four blocks from an "
                + "open shaft shows " + luminance(near) + " lux and 25 blocks from it " + luminance(far)
                + " lux, though Bedrock lowers no sky light through water.");
            // Under the biome's fog the green ahead is about six steps of an eight bit frame, so one step moves
            // blue over green by more than the share allowed.
            if (VibrantShaders.SCENE_LIGHT_PAST_ONE) assertHue(near, expected, "the biome's fog");
            assertHue(nearClear, expectedClear, "tp:clear");
            float skyHue = skyClear.z / skyClear.y;
            float fogHue = CLEAR_WATER.z / CLEAR_WATER.y;
            Assert.that(Math.abs(skyHue - fogHue) <= 1e-3f * fogHue, () -> "under tp:clear the sky's colour under "
                + "water is " + skyClear + ", blue over green " + skyHue + ", where its water fog colour's is "
                + fogHue + ".");
            float shownPlain = near[2] / near[1];
            float shownClear = nearClear[2] / nearClear[1];
            Assert.that(Math.abs(shownPlain - shownClear) > HUE_SHARE * shownClear, () -> "water in shade shows "
                + "blue over green " + shownPlain + " under the biome's fog and " + shownClear + " under tp:clear, "
                + "though the two water fog colours differ.");
        }
    }

    /** The water's albedo times the sky's colour under water, green and blue, the colour it scatters in. */
    private static float[] scattered(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            WaterOptics optics = WaterMedia.opticsAround(client.level, PlatformRender.mainCamera(client));
            Vector3f sky = CameraSkyLight.ambient().skyColour();
            return new float[] {optics.albedo()[1] * sky.y, optics.albedo()[2] * sky.z};
        });
    }

    private static float[] undergroundFog(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            int[] state = MadeImages.pixels(VibrantState.STATE).getPixelsABGR();
            int slot = StateSlot.UNDERGROUND_FOG.index();
            return new float[] {Float.intBitsToFloat(state[slot]), Float.intBitsToFloat(state[slot + 1]),
                Float.intBitsToFloat(state[slot + 2])};
        });
    }

    private static void assertHue(float[] shown, float[] expected, String fog) {
        float shownHue = shown[2] / shown[1];
        float scatteredHue = expected[1] / expected[0];
        Assert.that(Math.abs(shownHue - scatteredHue) <= HUE_SHARE * scatteredHue, () -> "under " + fog
            + " water in shade beside a shaft shows blue over green " + shownHue + ", where the sky's light it "
            + "scatters is " + scatteredHue + ".");
    }

    /** The scene light of the water straight ahead, the view turned along the room away from the shaft. */
    private static float[] waterAhead(ClientGameTestContext context, TestSingleplayerContext world, Vec3 eye) {
        world.getServer().runCommand("tp @a " + eye.x + " " + (eye.y - 1.62) + " " + eye.z);
        context.waitFor(client -> client.player.getEyePosition().distanceTo(eye) < 1e-3);
        Worlds.waitForChunks(world);
        Stage.lookAt(context, eye.add(0, 0, 20));
        VibrantShaders.waitForUnderwaterSky(context);
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        return frame.sceneAt(frame.width() / 2, frame.height() / 2);
    }

    private static float luminance(float[] colour) {
        return 0.2126f * colour[0] + 0.7152f * colour[1] + 0.0722f * colour[2];
    }
}
