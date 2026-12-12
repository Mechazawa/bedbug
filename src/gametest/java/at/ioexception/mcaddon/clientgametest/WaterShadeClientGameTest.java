package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.WaterMedia;
import at.ioexception.mcaddon.platform.Platform;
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
 */
public final class WaterShadeClientGameTest implements FabricClientGameTest {
    private static final int FLOOR = Stage.FLOOR;
    private static final double EYE_Y = FLOOR + 2.6;
    /** How many times brighter the water seen beside the shaft has to be than far from it. */
    private static final float BRIGHTER = 4;
    /** How far the blue over green of the water beside the shaft may stand from the scattered light's. */
    private static final float HUE_SHARE = 0.25f;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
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
                Platform.hideHud(client, true);
            });

            float[] near = waterAhead(context, world, new Vec3(0.5, EYE_Y, 1.5));
            float[] expected = context.computeOnClient(client -> {
                WaterOptics optics = WaterMedia.opticsAround(client.level, Platform.mainCamera(client));
                Vector3f sky = CameraSkyLight.ambient().skyColour();
                return new float[] {optics.albedo()[1] * sky.y, optics.albedo()[2] * sky.z};
            });
            float[] far = waterAhead(context, world, new Vec3(0.5, EYE_Y, 22.5));

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                VibrantParts.set(VibrantVisuals.WATER, false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            Assert.that(luminance(near) > BRIGHTER * luminance(far), () -> "water in shade four blocks from an "
                + "open shaft shows " + luminance(near) + " lux and 25 blocks from it " + luminance(far)
                + " lux, though Bedrock lowers no sky light through water.");
            float shown = near[2] / near[1];
            float scattered = expected[1] / expected[0];
            Assert.that(Math.abs(shown - scattered) <= HUE_SHARE * scattered, () -> "water in shade beside a "
                + "shaft shows blue over green " + shown + ", where the sky's light it scatters is " + scattered
                + ".");
        }
    }

    /** The scene light of the water straight ahead, the view turned along the room away from the shaft. */
    private static float[] waterAhead(ClientGameTestContext context, TestSingleplayerContext world, Vec3 eye) {
        world.getServer().runCommand("tp @a " + eye.x + " " + (eye.y - 1.62) + " " + eye.z);
        context.waitFor(client -> client.player.getEyePosition().distanceTo(eye) < 1e-3);
        Worlds.waitForChunks(world);
        Stage.lookAt(context, eye.add(0, 0, 20));
        context.waitTicks(20);
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        return frame.sceneAt(frame.width() / 2, frame.height() / 2);
    }

    private static float luminance(float[] colour) {
        return 0.2126f * colour[0] + 0.7152f * colour[1] + 0.0722f * colour[2];
    }
}
