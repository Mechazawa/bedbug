package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.BlockLightQuality;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.stream.IntStream;

/**
 * Under Block Light Quality Point Lights a torch beside a pool shows a glint on the water surface where
 * the surface mirrors it, as Bedrock's water surface takes the sun glint's BRDF from every point light of
 * its cluster (FINDINGS-RE section 110).
 *
 * A spectator floats over a pool one block deep in a closed room of black concrete, with a torch on a
 * stone post standing in the pool, and looks at the spot where the flat surface mirrors the torch's
 * middle, with the shader pack's clock held so the water's normal map stands still. It reads a patch
 * of the surface round that spot, short of the post. Point Lights also light the floor under the water
 * and the walls it reflects, which raises the patch smoothly against Standard; the glint raises a few
 * points of it far more. So each point's brightness under Point Lights over its brightness under
 * Standard is taken, and the largest of those over their median has to stand well above one.
 */
public final class WaterPointGlintClientGameTest implements FabricClientGameTest {
    /**
     * How far the largest rise from Standard to Point Lights has to stand over the patch's median rise:
     * about 2.6 with the glint, and 1.3 with it left out.
     */
    private static final double GLINT = 2;
    /** The shader pack's clock, held. */
    private static final float PINNED_SECONDS = 10;
    /** The patch: ACROSS points from 0.4 blocks short of the mirror point toward the torch, DEEP along z. */
    private static final int ACROSS = 15;
    private static final int DEEP = 7;
    private static final double STEP = 0.1;
    /** The height of a still water source's surface over its block's floor. */
    private static final double SURFACE = 8.0 / 9.0;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            VibrantShaders.steadyLight = true;
            VibrantShaders.pinnedSeconds = PINNED_SECONDS;
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set midnight");
            int floor = Stage.FLOOR + 1;
            world.getServer().runCommand("fillbiome -8 " + floor + " -5 8 " + (floor + 8) + " 5 minecraft:plains");
            world.getServer().runCommand("fill -7 " + floor + " -4 7 " + (floor + 7) + " 4"
                + " minecraft:black_concrete hollow");
            world.getServer().runCommand("fill -6 " + (floor + 1) + " -3 6 " + (floor + 1) + " 3 minecraft:water");
            world.getServer().runCommand("setblock 3 " + (floor + 1) + " 0 minecraft:stone");
            world.getServer().runCommand("setblock 3 " + (floor + 2) + " 0 minecraft:torch");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.WATER, true);
                PlatformRender.hideHud(client, true);
            });
            Vec3 eye = new Vec3(-3.5, floor + 4.0, 0.5);
            world.getServer().runCommand("tp @a " + eye.x + " " + (eye.y - 1.62) + " " + eye.z);
            context.waitFor(client -> client.player.getEyePosition().distanceTo(eye) < 1e-3);
            Worlds.waitForChunks(world);

            Vec3 mirrored = mirrorPoint(eye, new Vec3(3.5, floor + 2.5, 0.5), floor + 1 + SURFACE);
            List<Vec3> points = IntStream.range(0, ACROSS * DEEP)
                .mapToObj(index -> mirrored.add((index % ACROSS - 4) * STEP, 0, (index / ACROSS - DEEP / 2) * STEP))
                .toList();

            context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.STANDARD));
            int[] standard = shaders.pixelsAt(mirrored, points);
            context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.POINT_LIGHTS));
            int[] lit = shaders.pixelsAt(mirrored, points);
            context.runOnClient(client -> {
                BlockLightQuality.OPTION.set(BlockLightQuality.STANDARD);
                VibrantParts.set(VibrantVisuals.WATER, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("fill -7 " + floor + " -4 7 " + (floor + 7) + " 4 minecraft:air");
            world.getServer().runCommand("gamerule advance_time true");

            double[] rises = IntStream.range(0, points.size())
                .mapToDouble(index -> VibrantShaders.luminance(lit[index])
                    / Math.max(VibrantShaders.luminance(standard[index]), 1e-3))
                .sorted().toArray();
            double standsOut = rises[rises.length - 1] / rises[rises.length / 2];
            Assert.that(standsOut >= GLINT, () -> "from Standard to Point Lights the water round the mirrored torch "
                + "rises at most " + rises[rises.length - 1] + " times, against a median of " + rises[rises.length / 2]
                + ", so no point light glint stands out of it.");
        }
    }

    /** Where the ray from `eye` meets the flat surface at `height` on its way to `light`'s mirror image. */
    private static Vec3 mirrorPoint(Vec3 eye, Vec3 light, double height) {
        Vec3 image = new Vec3(light.x, 2 * height - light.y, light.z);
        double along = (eye.y - height) / (eye.y - image.y);
        return eye.add(image.subtract(eye).scale(along));
    }
}
