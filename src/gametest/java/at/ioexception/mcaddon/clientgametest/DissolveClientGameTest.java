package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Under Bedbug Vibrant the mask pass of the ender dragon's dissolve draws its colour, as Bedrock's does
 * under Vibrant Visuals (FINDINGS-RE 117.10).
 *
 * `tp:wane`'s skin is clear on the cube's sides and blue on its top, and its mask, a white texture, keeps
 * both. A side shows the mask's white where the skin drops its texel, and the top shows the skin over the
 * mask, which is drawn first.
 */
public final class DissolveClientGameTest implements FabricClientGameTest {
    // Java's dissolve, which a mask pass needs, is drawn from 26.
    //? if >=26 {
    private static final boolean DISSOLVES = true;
    //?} else {
    /*private static final boolean DISSOLVES = false;
    *///?}

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available() || !DISSOLVES) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            int floor = Stage.FLOOR;
            world.getServer().runCommand("summon tp:wane 0.5 " + (floor + 1) + " 2.5 {NoAI:1b}");
            Entities.waitForClient(context, "tp:wane");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));
            Vec3 top = new Vec3(0.5, floor + 1.5, 2.5);
            Stage.lookAt(context, top);
            context.waitTicks(20);

            // The middle of the side facing the player, and of the top beside the spark, which stands on it.
            int[] pixels = shaders.pixelsAt(top, List.of(new Vec3(0.5, floor + 1.25, 2.25),
                top.add(0.15625, 0, 0)));

            context.runOnClient(client -> PlatformRender.hideHud(client, false));
            Entities.discardAll(context, world.getServer(), "tp:wane");
            Assert.that(isWhite(pixels[0]), () -> "the side of tp:wane, where its skin is clear, shows "
                + Integer.toHexString(pixels[0]) + ", not the white of its mask.");
            Assert.that(isBlue(pixels[1]), () -> "the top of tp:wane shows " + Integer.toHexString(pixels[1])
                + ", not its blue skin over its mask.");
        }
    }

    private static boolean isWhite(int pixel) {
        return (pixel & 0xFF) < 1.3 * (pixel >> 16 & 0xFF);
    }

    private static boolean isBlue(int pixel) {
        return (pixel & 0xFF) > 2 * (pixel >> 16 & 0xFF);
    }
}
