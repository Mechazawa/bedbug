package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.VibrantDebug;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

/**
 * The terms {@link VibrantDebug} draws, read off the underside of a leaf at the edge of open air at
 * dusk, as FINDINGS-RE 87.1 and 87.2 read Bedrock's: the down face of a leaf under open sky stands at
 * full sky light, where the sky probe's weight is its ceiling, a half times the lighting's sky intensity
 * (FINDINGS-RE 116.4.5); its diffuse ambient is Bedrock's
 * sky ambient at that light (`SurfaceLight.Ambient.diffuse`); and its indirect specular is the probe
 * times that weight times the split sum `F0 A + B`, with nothing else in it.
 *
 * A block of oak leaves hangs four blocks over the stage with nothing round it, at 12400, so each corner
 * of its down face takes the sky light of the open air beside it, and the player looks straight up at it
 * under PBR and Sun Shadows with the reflections reading the probe alone. Each term is read before the
 * colour grade, at every pixel of a window round the middle that the deferred pass lit; a leaf's holes
 * show the sky, which no term lights.
 */
public final class LeafDuskClientGameTest implements FabricClientGameTest {
    private static final int LEAVES = Stage.FLOOR + 5;
    private static final long DUSK = 12400;
    /** The pixels either way of the middle of the frame the reading covers. */
    private static final int REACH = 30;
    /**
     * The sky probe's weight at full sky light: the cube of a whole fade, times 0.5, times the sky
     * intensity of 0.8 the test pack's whole-world lighting states.
     */
    private static final double FULL_WEIGHT = 0.5 * 0.8;
    /** How far a term read back through the grade's inverse may lie from what it stands for, as a share. */
    private static final double TOLERANCE = 0.02;
    /** The same for a product of three terms read back, each carrying the round trip's error of about 1 %. */
    private static final double PRODUCT_TOLERANCE = 0.06;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available() || !VibrantShaders.SCENE_LIGHT_PAST_ONE) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set " + DUSK);
            world.getServer().runCommand("setblock 0 " + LEAVES + " 0 oak_leaves[persistent=true]");
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.PBR, true);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
                Reflections.OPTION.set(Reflections.LOW);
            });
            Worlds.waitForChunks(world);
            Stage.lookAt(context, new Vec3(0.5, LEAVES, 0.5));
            VibrantShaders.waitForCameraSkyLight(context);

            Map<VibrantDebug, UngradedFrame.Frame> frames = new EnumMap<>(VibrantDebug.class);
            VibrantDebug before = context.computeOnClient(client -> VibrantDebug.drawn());
            try {
                for (VibrantDebug term : VibrantDebug.values()) {
                    context.runOnClient(client -> VibrantDebug.draw(term));
                    context.waitTicks(4);
                    frames.put(term, UngradedFrame.next(context));
                }
            } finally {
                context.runOnClient(client -> VibrantDebug.draw(before));
            }
            SurfaceLight.Ambient ambient = context.computeOnClient(client -> CameraSkyLight.ambient());
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                Reflections.OPTION.set(Reflections.OFF);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            UngradedFrame.Frame sky = frames.get(VibrantDebug.SKY);
            int lit = 0;
            for (int down = -REACH; down <= REACH; down++) {
                for (int across = -REACH; across <= REACH; across++) {
                    int x = sky.width() / 2 + across;
                    int y = sky.height() / 2 + down;
                    float[] levels = sky.sceneAt(x, y);
                    if (levels[0] <= 0) continue;
                    lit++;
                    assertTerms(frames, ambient, x, y, levels);
                }
            }
            int counted = lit;
            Assert.that(counted > REACH * REACH, () -> "only " + counted + " pixels of the window show the leaves.");
        }
    }

    private static void assertTerms(Map<VibrantDebug, UngradedFrame.Frame> frames, SurfaceLight.Ambient ambient,
        int x, int y, float[] levels) {
        String where = " at (" + x + ", " + y + ")";
        Assert.that(Math.abs(levels[0] - 1) <= TOLERANCE && Math.abs(levels[1] - FULL_WEIGHT) <= TOLERANCE,
            () -> "a leaf's underside under open sky stands at sky light " + levels[0] + " with a probe weight of "
                + levels[1] + where + ", where it takes the whole sky light and a weight of " + FULL_WEIGHT + ".");

        float[] drawn = frames.get(VibrantDebug.AMBIENT).sceneAt(x, y);
        // Each corner of the face stands at full sky light; the reading of the level carries the round trip's
        // error, which the fifth power would multiply.
        Vector3f expected = ambient.diffuse(1, new Vector3f()).div(SurfaceLight.PER_LUX);
        float[] wanted = {expected.x, expected.y, expected.z};
        Assert.that(near(drawn, wanted, TOLERANCE), () -> "a leaf's underside takes a diffuse ambient of "
            + Arrays.toString(drawn) + " lux" + where + ", where Bedrock's sky ambient gives " + Arrays.toString(wanted)
            + ".");

        float[] specular = frames.get(VibrantDebug.SPECULAR).sceneAt(x, y);
        float[] probe = frames.get(VibrantDebug.PROBE).sceneAt(x, y);
        float split = frames.get(VibrantDebug.SPLIT).sceneAt(x, y)[0];
        float[] product = {probe[0] * levels[1] * split, probe[1] * levels[1] * split, probe[2] * levels[1] * split};
        Assert.that(near(specular, product, PRODUCT_TOLERANCE), () -> "a leaf's indirect specular is "
            + Arrays.toString(specular)
            + " lux" + where + ", where the probe " + Arrays.toString(probe) + " times its weight " + levels[1]
            + " and the split sum " + split + " give " + Arrays.toString(product) + ".");
    }

    /** Whether every channel of `drawn` lies within `tolerance` of `wanted`, as a share of it. */
    private static boolean near(float[] drawn, float[] wanted, double tolerance) {
        for (int channel = 0; channel < 3; channel++) {
            if (Math.abs(drawn[channel] - wanted[channel]) > tolerance * Math.max(wanted[channel], 1e-3)) return false;
        }
        return true;
    }
}
