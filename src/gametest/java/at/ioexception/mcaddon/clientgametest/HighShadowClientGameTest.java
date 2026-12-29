package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.world.phys.Vec3;


/**
 * Bedbug Vibrant lights and shades a floor far above the clouds the same in every chunk.
 *
 * A floor of smooth stone at a height of 220 spans the corner of four chunks, with nothing round it
 * and the clouds drawn below. With Sun Shadows on and the sun three degrees over the western horizon,
 * two points of the floor mirrored about the player's view across a chunk border are equally lit.
 * Then, with the sun 28 degrees up and the player standing still, a wall three blocks high is built
 * along the floor's western edge in the chunks south of that border only: its shadow darkens the
 * southern point and leaves the northern one lit.
 */
public final class HighShadowClientGameTest implements FabricClientGameTest {
    private static final int FLOOR = 220;
    /** The clock that puts the sun three degrees over the western horizon. */
    private static final int SUNSET = 12600;
    /** The clock that puts the sun 28 degrees over the western horizon. */
    private static final int AFTERNOON = 11000;
    /** Two mirrored points of one floor differ by no more than this share of their brightness. */
    private static final double SAME = 0.1;
    /**
     * A point in the wall's shadow keeps at most this share of the sunlit point's brightness. The
     * shaded point keeps Bedrock's sky ambient, which leaves it at about 0.8 of the sunlit one.
     */
    private static final double SHADED = 0.9;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            CloudStatus clouds = context.computeOnClient(client -> client.options.cloudStatus().get());
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                client.options.cloudStatus().set(CloudStatus.FANCY);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
            });
            world.getServer().runCommand("fill -8 " + FLOOR + " -8 8 " + FLOOR + " 8 minecraft:smooth_stone");
            world.getServer().runCommand("time set " + SUNSET);
            world.getServer().runCommand("tp @a 6.5 " + (FLOOR + 2) + " 0.5");
            context.waitFor(client -> client.player.getY() == FLOOR + 2);
            Worlds.waitForChunks(world);

            double north = VibrantShaders.luminance(shaders.pixelAt(new Vec3(-3.5, FLOOR + 1, -3.5)));
            double south = VibrantShaders.luminance(shaders.pixelAt(new Vec3(-3.5, FLOOR + 1, 4.5)));
            Assert.that(Math.abs(north - south) <= SAME * Math.max(north, south), () -> "a floor at "
                + FLOOR + " under the setting sun is " + north + " bright north of a chunk border and "
                + south + " south of it.");

            world.getServer().runCommand("time set " + AFTERNOON);
            world.getServer().runCommand("fill -8 " + (FLOOR + 1) + " 1 -8 " + (FLOOR + 3) + " 8 minecraft:stone");
            context.waitTicks(40);
            double sunlit = VibrantShaders.luminance(shaders.pixelAt(new Vec3(-5.5, FLOOR + 1, -3.5)));
            double shaded = VibrantShaders.luminance(shaders.pixelAt(new Vec3(-5.5, FLOOR + 1, 4.5)));
            Assert.that(shaded <= SHADED * sunlit, () -> "a wall built west of a floor at " + FLOOR
                + " left the point behind it " + shaded + " bright against " + sunlit + " for the sunlit point"
                + " beside it.");

            world.getServer().runCommand("fill -8 " + FLOOR + " -8 8 " + (FLOOR + 3) + " 8 minecraft:air");
            world.getServer().runCommand("gamerule advance_time true");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                client.options.cloudStatus().set(clouds);
                PlatformRender.hideHud(client, false);
            });
        }
    }
}
