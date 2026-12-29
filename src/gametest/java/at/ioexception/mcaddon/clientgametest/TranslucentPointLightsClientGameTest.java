package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.BlockLightQuality;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Under Block Light Quality Point Lights a point light lights a translucent block's face that looks at
 * it, as Bedrock's forward translucent pass takes the clustered point lights (FINDINGS-RE sections 76.3
 * and 91.1).
 *
 * The player stands in a closed room of black concrete with a torch on its floor and a block of ice
 * two blocks east of the torch. The ice's west face looks at the torch; its north face lies along the
 * line to it and takes none of its point light. Under Standard both faces take Java's block light alike
 * (by Java's shade of each), so the west face's brightness over the north face's is the same share of
 * itself under Standard and under Point Lights, unless the point light reaches the west face. The
 * concrete behind the ice is black, so what shows through the ice barely moves.
 */
public final class TranslucentPointLightsClientGameTest implements FabricClientGameTest {
    /**
     * How far the west face's share of the north face's brightness rises under Point Lights: about 1.64,
     * and 1.02 where the point light misses the ice.
     */
    private static final double LIT = 1.3;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            VibrantShaders.steadyLight = true;
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));

            int floor = Stage.FLOOR + 1;
            world.getServer().runCommand("fill -5 " + floor + " -5 5 " + (floor + 6) + " 5"
                + " minecraft:black_concrete hollow");
            world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:torch");
            world.getServer().runCommand("setblock 2 " + (floor + 1) + " 0 minecraft:ice");
            world.getServer().runCommand("tp @a -1.5 " + (floor + 1) + " -3.5");
            context.waitFor(client -> client.player.getZ() == -3.5);
            Worlds.waitForChunks(world);
            Vec3 west = new Vec3(1.99, floor + 1.5, 0.5);
            Vec3 north = new Vec3(2.5, floor + 1.5, -0.01);
            List<Vec3> points = List.of(west, north);
            Vec3 between = new Vec3(2.0, floor + 1.5, 0.0);

            context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.STANDARD));
            int[] standard = shaders.pixelsAt(between, points);
            context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.POINT_LIGHTS));
            int[] lit = shaders.pixelsAt(between, points);
            context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.STANDARD));
            world.getServer().runCommand("fill -5 " + floor + " -5 5 " + (floor + 6) + " 5 minecraft:air");
            context.runOnClient(client -> PlatformRender.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");

            double rise = share(lit) / Math.max(share(standard), 1e-3);
            Assert.that(rise >= LIT, () -> "under Point Lights the ice's face toward the torch keeps " + rise
                + " of its share of the face beside it under Standard (" + hex(lit) + " against "
                + hex(standard) + ").");
        }
    }

    private static double share(int[] pixels) {
        return VibrantShaders.luminance(pixels[0]) / Math.max(VibrantShaders.luminance(pixels[1]), 1e-3);
    }

    private static String hex(int[] pixels) {
        return Integer.toHexString(pixels[0] & 0xFFFFFF) + " over " + Integer.toHexString(pixels[1] & 0xFFFFFF);
    }
}
