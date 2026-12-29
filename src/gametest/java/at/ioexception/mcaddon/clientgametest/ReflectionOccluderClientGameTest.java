package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * A screen space reflection is found past nearer geometry that hides the reflected ray on screen.
 *
 * A floor of `tp:mirror`, a smooth metal, runs out to a wall of lime concrete, and a hedge of leaves
 * three blocks deep stands nearer than the wall, hiding its lower part. The camera stands over the
 * floor. A point of the floor beside the hedge reflects the wall low down, and so does a point
 * straight past the hedge, whose reflected ray runs behind the hedge on screen and comes out above
 * it in front of the wall. Under Screen space both points reflect the lime wall alike.
 */
public final class ReflectionOccluderClientGameTest implements FabricClientGameTest {
    /**
     * How far the hidden point's green over blue may fall short of the open point's, in steps of eight
     * bits. The hidden point's ray comes out above the hedge, further along than the open point's, and
     * the fade over the steps taken lays a little more of the sky probe over it. A march that loses the
     * ray behind the hedge leaves the point short by about 140.
     */
    private static final int SAME_WALL = 40;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            int floor = Stage.FLOOR;
            world.getServer().runCommand("fill -40 " + (floor - 1) + " -4 40 " + (floor - 1) + " 60 minecraft:stone");
            world.getServer().runCommand("fill -40 " + floor + " -4 40 " + (floor + 14) + " 60 minecraft:air");
            world.getServer().runCommand("fill -40 " + floor + " -4 40 " + floor + " 56 tp:mirror");
            world.getServer().runCommand("fill -40 " + floor + " 57 40 " + (floor + 12) + " 57 "
                + "minecraft:lime_concrete");
            world.getServer().runCommand("fill 1 " + (floor + 4) + " 15 8 " + (floor + 6) + " 17 "
                + "minecraft:oak_leaves[persistent=true]");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, true);
                Reflections.OPTION.set(Reflections.ULTRA);
                PlatformRender.hideHud(client, true);
            });
            world.getServer().runCommand("tp @a 0.5 " + (floor + 4) + " 0.5 0 0");
            context.waitFor(client -> client.player.getY() == floor + 4);
            Worlds.waitForChunks(world);

            // From the eyes, 4.62 blocks over the mirror, each point's reflected ray meets the wall
            // about five blocks up, where the hedge hides it from the eyes for the hidden point.
            int open = shaders.pixelAt(new Vec3(-10.5, floor + 1, 28));
            int hidden = shaders.pixelAt(new Vec3(4.5, floor + 1, 28));

            context.runOnClient(client -> {
                Reflections.OPTION.set(Reflections.OFF);
                VibrantParts.set(VibrantVisuals.PBR, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            int openGreen = (open >> 8 & 0xFF) - (open & 0xFF);
            int hiddenGreen = (hidden >> 8 & 0xFF) - (hidden & 0xFF);
            Assert.that(hiddenGreen >= openGreen - SAME_WALL, () -> "under Screen space the mirror reflecting"
                + " the wall behind the hedge is " + Integer.toHexString(hidden & 0xFFFFFF) + " against "
                + Integer.toHexString(open & 0xFFFFFF) + " beside the hedge, though both reflect the lime wall.");
        }
    }
}
