package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.stream.IntStream;

/**
 * Bedbug Vibrant lights a face seen from behind and a particle as Bedrock does, rather than black.
 *
 * First a block marker particle of white concrete hangs in the air at noon, the world frozen. A
 * particle carries no normal of its own, and Bedrock's particle quads face the camera, so with Sun
 * Shadows on it is lit the same whichever way the camera looks at it: the player reads it from the
 * south and from the north, and each reading keeps at least {@link #PARTICLE_SHARE} of the brightness
 * Java gives it, and the two lie within {@link #SAME} of each other.
 *
 * Then a bee hangs over the player, who looks straight up at it. Its wings are boxes of no height, so
 * their faces turned up are drawn last and seen from behind. The split sum Bedrock's indirect specular
 * reads at a surface seen edge on or from behind is the table's value there, so with Sun Shadows on no
 * pixel Java draws in colour comes out black.
 */
public final class LitFromBehindClientGameTest implements FabricClientGameTest {
    /** The particle faces the camera with the noon sun nearly overhead, so the ambient light is most of it. */
    private static final double PARTICLE_SHARE = 0.3;
    private static final double SAME = 0.1;
    /** A channel at or under this is black: the composite pass writes nought where its light was not a number. */
    private static final int BLACK = 2;
    /** And a pixel Java draws at this luminance or more is drawn in colour. */
    private static final double COLOURED = 30;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));
            int floor = Stage.FLOOR + 1;

            Vec3 marker = new Vec3(0.5, floor + 1.5, 0.5);
            world.getServer().runCommand("particle minecraft:block_marker{block_state:\"minecraft:white_concrete\"} "
                + marker.x + " " + marker.y + " " + marker.z);
            // The particle engine adds a new particle on its next tick, which a frozen world does not run.
            context.waitTicks(3);
            world.getServer().runCommand("tick freeze");
            particleFacesTheCamera(context, world, shaders, floor, marker);
            world.getServer().runCommand("tick unfreeze");

            wingSeenFromBelow(context, world, shaders, floor);

            context.runOnClient(client -> PlatformRender.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    private static void particleFacesTheCamera(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor, Vec3 marker) {
        double[] shares = IntStream.of(-1, 1).mapToDouble(side -> {
            world.getServer().runCommand("tp @a 0.5 " + floor + " " + (marker.z + side * 4));
            context.waitFor(client -> client.player.getZ() == marker.z + side * 4);
            int java = shaders.pixelAt(marker);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
            int lit = shaders.pixelAt(marker);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
            double share = VibrantShaders.luminance(lit) / VibrantShaders.luminance(java);
            Assert.that(share >= PARTICLE_SHARE, () -> "with Sun Shadows on the particle seen from z = "
                + (marker.z + side * 4) + " is " + Integer.toHexString(lit & 0xFFFFFF) + ", " + share
                + " of the brightness Java gives it (" + Integer.toHexString(java & 0xFFFFFF) + ").");
            return share;
        }).toArray();
        Assert.that(Math.abs(shares[0] - shares[1]) <= SAME, () -> "with Sun Shadows on the particle keeps "
            + shares[0] + " of Java's brightness seen from the north and " + shares[1] + " seen from the south.");
    }

    private static void wingSeenFromBelow(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor) {
        world.getServer().runCommand("summon minecraft:bee 0.5 " + (floor + 3) + " 0.5"
            + " {NoAI:1b,NoGravity:1b,Rotation:[0f,0f]}");
        world.getServer().runCommand("tp @a 0.5 " + floor + " 0.5 0 -90");
        context.waitFor(client -> client.player.getZ() == 0.5);
        context.getInput().lookAt(0, -90);
        world.getServer().runCommand("tick freeze");
        context.waitTicks(10);
        int[] java = shaders.frame();
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        context.waitTicks(3);
        int[] lit = shaders.frame();
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
        world.getServer().runCommand("tick unfreeze");
        world.getServer().runCommand("kill @e[type=minecraft:bee]");

        long blackened = IntStream.range(0, java.length)
            .filter(index -> VibrantShaders.luminance(java[index]) >= COLOURED && black(lit[index])).count();
        Assert.that(blackened == 0, () -> "with Sun Shadows on " + blackened + " pixels of the bee seen from below"
            + " that Java draws in colour come out black.");
    }

    private static boolean black(int pixel) {
        return (pixel >> 16 & 0xFF) <= BLACK && (pixel >> 8 & 0xFF) <= BLACK && (pixel & 0xFF) <= BLACK;
    }
}
