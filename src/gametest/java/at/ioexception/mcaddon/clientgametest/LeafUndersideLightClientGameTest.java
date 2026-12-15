package at.ioexception.mcaddon.clientgametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * While Bedbug Vibrant draws, a leaf's underside carries the sky light Bedrock's mesher gives it
 * (FINDINGS-RE sections 86.1 and 86.2, read from the Bedrock client 1.26.65.1).
 *
 * Under a single layer of oak leaves, 11 by 11 and open to the sky, each leaf stores 14 and the air
 * under the inner leaves 13, in both editions. Bedrock gives a face's corner the highest of the face's
 * own block and the four blocks round the corner in front of it, so every inner underside reads 14 at
 * dusk, where the deferred pass weighs the sky reflection at `((14 x 16 / 15 - 12) / 3)^3`, 0.93. Java's
 * smooth lighting takes the mean of the four, 13, which weighs it at 0.24. An edge leaf's corners
 * on the open side take the open air's 15. The light is read where Sodium meshes it, through its own
 * corner blend, and with Bedbug Vibrant put away again it is Java's mean.
 */
public final class LeafUndersideLightClientGameTest implements FabricClientGameTest {
    private static final int DUSK = 12400;
    private static final int HALF_WIDTH = 5;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            int slab;
            try (VibrantShaders _ = VibrantShaders.choose(context)) {
                Stage.build(context, world, "spectator");
                world.getServer().runCommand("gamerule advance_time false");
                world.getServer().runCommand("time set " + DUSK);
                slab = Stage.FLOOR + 4;
                world.getServer().runCommand("fill " + -HALF_WIDTH + " " + slab + " " + -HALF_WIDTH + " " + HALF_WIDTH
                    + " " + slab + " " + HALF_WIDTH + " minecraft:oak_leaves[persistent=true]");
                BlockPos inner = new BlockPos(0, slab, 0);
                context.waitFor(client -> client.level.getBrightness(LightLayer.SKY, inner) == 14
                    && client.level.getBrightness(LightLayer.SKY, inner.below()) == 13);

                double[] innerCorners = corners(context, inner);
                if (Arrays.stream(innerCorners).anyMatch(level -> level != 14)) {
                    throw new AssertionError("An inner leaf's underside under one layer of leaves takes sky "
                        + Arrays.toString(innerCorners) + " at its corners, where Bedrock's mesher gives it the "
                        + "leaf's own 14.");
                }
                double[] edgeCorners = corners(context, new BlockPos(HALF_WIDTH, slab, 0));
                Arrays.sort(edgeCorners);
                if (!Arrays.equals(edgeCorners, new double[] {14, 14, 15, 15})) {
                    throw new AssertionError("An edge leaf's underside takes sky " + Arrays.toString(edgeCorners)
                        + " at its corners, where Bedrock's mesher gives the open side 15 and the inner side 14.");
                }
            }
            double[] javas = corners(context, new BlockPos(0, slab, 0));
            if (Arrays.stream(javas).anyMatch(level -> level != 13)) {
                throw new AssertionError("Without Bedbug Vibrant an inner leaf's underside takes sky "
                    + Arrays.toString(javas) + ", where Java's smooth lighting gives it the mean of the air, 13.");
            }
        }
    }

    /** The sky level Sodium's smooth lighting gives each corner of the underside of the block at `leaf`. */
    private static double[] corners(ClientGameTestContext context, BlockPos leaf) {
        return context.computeOnClient(client -> {
            try {
                return sodiumCorners(client, leaf);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError("Sodium's light pipeline could not be reached.", failure);
            }
        });
    }

    private static double[] sodiumCorners(Minecraft client, BlockPos leaf) throws ReflectiveOperationException {
        String light = "net.caffeinemc.mods.sodium.client.model.light.";
        Class<?> access = Class.forName(light + "data.LightDataAccess");
        Class<?> cacheClass = Class.forName(light + "data.ArrayLightDataCache");
        Object cache = cacheClass.getConstructors()[0].newInstance(client.level);
        cacheClass.getMethod("reset", SectionPos.class).invoke(cache, SectionPos.of(leaf));
        Class<?> faceClass = Class.forName(light + "smooth.AoFaceData");
        Constructor<?> make = faceClass.getDeclaredConstructor();
        make.setAccessible(true);
        Object face = make.newInstance();
        Method init = faceClass.getMethod("initLightData", access, BlockPos.class, Direction.class, boolean.class);
        init.setAccessible(true);
        init.invoke(face, cache, leaf, Direction.DOWN, true);
        java.lang.reflect.Field corners = faceClass.getField("lm");
        corners.setAccessible(true);
        int[] packed = (int[]) corners.get(face);
        return Arrays.stream(packed).mapToDouble(corner -> (corner >>> 16 & 0xFF) / 16.0).toArray();
    }
}
