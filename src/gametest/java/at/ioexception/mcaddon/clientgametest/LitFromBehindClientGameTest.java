package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import java.util.stream.IntStream;

/**
 * Bedbug Vibrant lights a face seen from behind as Bedrock does, rather than black.
 *
 * A bee hangs over the player, who looks straight up at it. Its wings are boxes of no height, so
 * their faces turned up are drawn last and seen from behind. The split sum Bedrock's indirect specular
 * reads at a surface seen edge on or from behind is the table's value there, so with Sun Shadows on no
 * pixel Java draws in colour comes out black.
 */
public final class LitFromBehindClientGameTest implements FabricClientGameTest {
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
            context.runOnClient(client -> Platform.hideHud(client, true));
            int floor = Stage.FLOOR + 1;

            wingSeenFromBelow(context, world, shaders, floor);

            context.runOnClient(client -> Platform.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");
        }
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
        context.runOnClient(client -> VibrantVisuals.SUN_SHADOWS.option.set(true));
        context.waitTicks(3);
        int[] lit = shaders.frame();
        context.runOnClient(client -> VibrantVisuals.SUN_SHADOWS.option.set(false));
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
