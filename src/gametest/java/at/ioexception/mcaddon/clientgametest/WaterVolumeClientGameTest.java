package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * Bedbug Vibrant counts the water between the eye and what it sees by view depth, as Bedrock's volume
 * steps through its depth slices, and lets the light under a caustic line pass on past one.
 *
 * A spectator floats just under the surface of the test pack's murky water at noon, with the sun
 * straight overhead, facing a wall of black concrete a block off. What the wall shows is the light the
 * water scatters toward the eye, and the water fog of `tp:clear` ends four thousand blocks off, so it
 * fogs nothing. A point of the wall straight ahead and one 45 degrees to the side lie at the same view
 * depth, so they show the same light, where counting the length of the ray gives the side one 1.4
 * times the water. Both are read before the colour grade (`UngradedFrame`), as its local exposure
 * lights the two differently.
 *
 * The spectator then looks down at a white concrete floor 0.6 blocks under the eye, with the shader
 * pack's clock held so the caustics show one frame. They gather the sun into lines several times as
 * bright as the sun alone, and the brightest pixel has to show past the light a pixel of one holds,
 * which the frame once cut the lines at.
 */
public final class WaterVolumeClientGameTest implements FabricClientGameTest {
    private static final int FLOOR = Stage.FLOOR;
    private static final int PATIENCE = 100;
    /** The spectator's feet, so its eyes stand 0.3 blocks under the surface. */
    private static final double FEET = FLOOR + 0.88 - 0.3 - 1.62;
    /** How far apart in scene light the two wall points may read, as a share of the nearer one. */
    private static final float SAME_DEPTH = 0.04f;
    /** The shader pack's clock while the floor is read, so the caustics show one frame of their strip. */
    private static final float PINNED_SECONDS = 10;
    /** The square of floor searched for the brightest pixel, in pixels either way of its middle. */
    private static final int FLOOR_REACH = 200;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("fillbiome 28 100 -16 56 136 16 minecraft:plains");
            world.getServer().runCommand("fill 30 " + (FLOOR - 5) + " -12 52 " + FLOOR + " 12 "
                + "minecraft:black_concrete");
            world.getServer().runCommand("fill 31 " + (FLOOR - 4) + " -11 51 " + FLOOR + " 9 minecraft:water");
            world.getServer().runCommand("fill 31 " + (FLOOR - 4) + " -11 51 " + (FLOOR - 1) + " -2 "
                + "minecraft:white_concrete");
            world.getServer().runCommand("bedrock fog @a push tp:clear clear");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.WATER, true);
                VibrantParts.set(VibrantVisuals.PBR, true);
                PlatformRender.hideHud(client, true);
            });
            Worlds.waitForClient(context, client -> ClientSession.current().fog() != null, PATIENCE,
                () -> "the pushed tp:clear never reached the client.");

            world.getServer().runCommand("tp @a 41.5 " + FEET + " 9.0");
            context.waitFor(client -> client.player.getZ() == 9);
            Worlds.waitForChunks(world);
            double eye = context.computeOnClient(client -> client.player.getEyeY());
            Vec3 ahead = new Vec3(41.5, eye, 10);
            Vec3 aside = new Vec3(42.5, eye, 10);
            Stage.lookAt(context, ahead);
            VibrantShaders.waitForUnderwaterSky(context);
            UngradedFrame.Frame wall = UngradedFrame.next(context);
            float straight = luminance(sceneOf(shaders, wall, ahead));
            float slanted = luminance(sceneOf(shaders, wall, aside));

            world.getServer().runCommand("tp @a 41.5 " + FEET + " -6.5");
            context.waitFor(client -> client.player.getZ() == -6.5);
            VibrantShaders.pinnedSeconds = PINNED_SECONDS;
            Stage.lookAt(context, new Vec3(41.5, FLOOR, -6));
            VibrantShaders.waitForUnderwaterSky(context);
            UngradedFrame.Frame floor = UngradedFrame.next(context);
            float brightest = 0;
            for (int down = -FLOOR_REACH; down <= FLOOR_REACH; down++) {
                for (int across = -FLOOR_REACH; across <= FLOOR_REACH; across++) {
                    float[] scene = floor.sceneAt(floor.width() / 2 + across, floor.height() / 2 + down);
                    brightest = Math.max(brightest, Math.max(scene[0], Math.max(scene[1], scene[2])));
                }
            }

            VibrantShaders.pinnedSeconds = Float.NaN;
            world.getServer().runCommand("bedrock fog @a pop clear");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                VibrantParts.set(VibrantVisuals.WATER, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            Assert.that(Math.abs(slanted - straight) <= SAME_DEPTH * straight, () -> "under water a black wall "
                + "a block of view depth off shows " + straight + " lux straight ahead and " + slanted
                + " lux 45 degrees to the side, though the volume counts its water by view depth.");
            float one = 1 / SurfaceLight.PER_LUX;
            float found = brightest;
            Assert.that(found > one, () -> "the brightest caustic line on a white floor just under the "
                + "eye shows " + found + " lux, where a pixel of one holds " + one + ".");
        }
    }

    private static float[] sceneOf(VibrantShaders shaders, UngradedFrame.Frame frame, Vec3 point) {
        int[] place = shaders.placeOf(point, frame.width(), frame.height());
        return frame.sceneAt(place[0], place[1]);
    }

    private static float luminance(float[] colour) {
        return 0.2126f * colour[0] + 0.7152f * colour[1] + 0.0722f * colour[2];
    }
}
