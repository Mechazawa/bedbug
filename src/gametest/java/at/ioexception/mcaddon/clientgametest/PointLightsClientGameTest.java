package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * Bedbug Vibrant lights a room from the blocks that shed light in it the way Bedrock's point lights
 * do.
 *
 * The player stands in a closed room of white concrete with a torch on its floor. Java's block light
 * falls by a level a block, so the floor four blocks from the torch keeps most of the brightness of
 * the floor beside it. With Point Lights on, the torch lights the floor by the inverse square and the
 * block light keeps only Bedrock's ambient weight, so the floor four blocks off is far darker than
 * Java draws it, and far darker against the floor beside the torch.
 *
 * Then `tp:haze` fills the room. With Volumetric Fog on and Point Lights off a closed room's air
 * scatters no light; with both on the air round the torch scatters its light toward the player.
 */
public final class PointLightsClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    /** Bedrock's inverse square leaves the far floor under this share of the brightness Java gives it. */
    private static final double DARK_BETWEEN = 0.6;
    /** And makes the near floor at least this many times as bright against the far floor as Java does. */
    private static final double SHARPER = 2;
    /** The light the air round the torch scatters to a wall beyond it, in steps of the red channel. */
    private static final int SCATTERED = 4;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            context.runOnClient(client -> Platform.hideHud(client, true));

            int floor = Stage.FLOOR + 1;
            world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 6) + " 6"
                + " minecraft:white_concrete hollow");
            world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:torch");
            world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 4.5");
            context.waitFor(client -> client.player.getZ() == 4.5);
            Worlds.waitForChunks(world);
            Vec3 near = new Vec3(1.5, floor + 1, 0.5);
            Vec3 far = new Vec3(4.5, floor + 1, 0.5);
            Vec3 wall = new Vec3(-5, floor + 2.5, 0.5);

            int javaNear = shaders.pixelAt(near);
            int javaFar = shaders.pixelAt(far);
            int javaWall = shaders.pixelAt(wall);
            context.runOnClient(client -> VibrantVisuals.POINT_LIGHTS.option.set(true));
            int pointNear = shaders.pixelAt(near);
            int pointFar = shaders.pixelAt(far);
            int pointWall = shaders.pixelAt(wall);
            context.runOnClient(client -> VibrantVisuals.POINT_LIGHTS.option.set(false));
            double farShare = VibrantShaders.luminance(pointFar) / VibrantShaders.luminance(javaFar);
            Assert.that(farShare <= DARK_BETWEEN, () -> "with Point Lights on the floor four blocks from the torch"
                + " keeps " + farShare + " of the brightness Java gives it (" + Integer.toHexString(pointFar & 0xFFFFFF)
                + " against " + Integer.toHexString(javaFar & 0xFFFFFF) + ").");
            double javaRatio = VibrantShaders.luminance(javaNear) / VibrantShaders.luminance(javaFar);
            double pointRatio = VibrantShaders.luminance(pointNear) / VibrantShaders.luminance(pointFar);
            Assert.that(pointRatio >= javaRatio * SHARPER, () -> "with Point Lights on the floor beside the torch is "
                + pointRatio + " times as bright as the floor four blocks off, against " + javaRatio
                + " in Java's colours.");

            hazeScatters(context, world, shaders, wall, javaWall, pointWall);

            world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 6) + " 6 minecraft:air");
            context.runOnClient(client -> Platform.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    private static void hazeScatters(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, Vec3 wall, int javaWall, int pointWall) {
        world.getServer().runCommand("bedrock fog @a push tp:haze haze");
        Worlds.waitForClient(context, client -> PlayerFog.active() != null, PATIENCE,
            () -> "the pushed tp:haze never reached the client.");
        context.runOnClient(client -> VibrantVisuals.VOLUMETRIC_FOG.option.set(true));
        int hazyWithout = shaders.pixelAt(wall);
        context.runOnClient(client -> VibrantVisuals.POINT_LIGHTS.option.set(true));
        int hazyWith = shaders.pixelAt(wall);
        context.runOnClient(client -> {
            VibrantVisuals.POINT_LIGHTS.option.set(false);
            VibrantVisuals.VOLUMETRIC_FOG.option.set(false);
        });
        world.getServer().runCommand("bedrock fog @a pop haze");

        int withoutGain = (hazyWithout >> 16 & 0xFF) - (javaWall >> 16 & 0xFF);
        int withGain = (hazyWith >> 16 & 0xFF) - (pointWall >> 16 & 0xFF);
        Assert.that(withGain - withoutGain >= SCATTERED, () -> "with Point Lights on the haze round the torch added "
            + withGain + " to the wall's red beyond it, against " + withoutGain + " with Point Lights off ("
            + Integer.toHexString(pointWall & 0xFFFFFF) + " to " + Integer.toHexString(hazyWith & 0xFFFFFF) + ", "
            + Integer.toHexString(javaWall & 0xFFFFFF) + " to " + Integer.toHexString(hazyWithout & 0xFFFFFF) + ").");
    }
}
