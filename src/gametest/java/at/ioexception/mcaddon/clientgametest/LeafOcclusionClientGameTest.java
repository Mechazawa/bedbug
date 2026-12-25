package at.ioexception.mcaddon.clientgametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;

import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.List;

/**
 * While Bedbug Vibrant draws, the corners of a leaf face take the occlusion Bedrock's mesher gives
 * them (FINDINGS-RE section 113.3, read from the Bedrock client 1.26.65.1): of the block in front, the
 * two side blocks touching the corner and the diagonal block, in the layer the face looks into, each
 * that counts takes 0.2 off, and the diagonal is always read.
 *
 * Each case stands a lone leaf in the air with blocks under it and reads the occlusion Sodium gives the
 * corners of its underside, sorted. Two logs beside a corner with air between them leave it at 0.6,
 * where Java's smooth lighting reads a log in place of the air and gives 0.4; a block of stone and
 * Java's own lighting keep 0.4. A bottom slab counts for nothing, and so do glass and ice, which
 * Bedrock reads as air beside a leaf (114.4), where Java's occlusion counts ice.
 */
public final class LeafOcclusionClientGameTest implements FabricClientGameTest {
    private static final int HEIGHT = Stage.FLOOR + 12;
    private static final String LEAF = "minecraft:oak_leaves[persistent=true]";
    private static final String LOG = "minecraft:oak_log";

    /** What stands in the layer under the leaf, by offset across, and the corners Bedrock gives it. */
    private record Arrangement(String name, String block, List<int[]> under, float[] corners) {
    }

    private static final List<Arrangement> ARRANGEMENTS = List.of(
        new Arrangement("air", null, List.of(), new float[] {1, 1, 1, 1}),
        new Arrangement("a leaf beside it", LEAF, List.of(new int[] {1, 0}), new float[] {0.8F, 0.8F, 1, 1}),
        new Arrangement("a leaf on the diagonal", LEAF, List.of(new int[] {1, 1}), new float[] {0.8F, 1, 1, 1}),
        new Arrangement("two logs beside a corner of air", LOG, List.of(new int[] {1, 0}, new int[] {0, 1}),
            new float[] {0.6F, 0.8F, 0.8F, 1}),
        new Arrangement("two stone blocks beside a corner of air", "minecraft:stone",
            List.of(new int[] {1, 0}, new int[] {0, 1}), new float[] {0.6F, 0.8F, 0.8F, 1}),
        new Arrangement("a bottom slab beside it", "minecraft:stone_slab[type=bottom]",
            List.of(new int[] {1, 0}), new float[] {1, 1, 1, 1}),
        new Arrangement("glass under it and beside a corner", "minecraft:glass",
            List.of(new int[] {0, 0}, new int[] {1, 0}, new int[] {0, 1}), new float[] {1, 1, 1, 1}),
        new Arrangement("ice under it and beside a corner", "minecraft:ice",
            List.of(new int[] {0, 0}, new int[] {1, 0}, new int[] {0, 1}), new float[] {1, 1, 1, 1}));

    private static final float[] JAVAS_LOG_CORNER = {0.4F, 0.8F, 0.8F, 1};

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            BlockPos stoneHolder;
            BlockPos logLeaf;
            try (VibrantShaders _ = VibrantShaders.choose(context)) {
                Stage.build(context, world, "spectator");
                for (int i = 0; i < ARRANGEMENTS.size(); i++) build(world, ARRANGEMENTS.get(i), leafAt(i), LEAF);
                stoneHolder = leafAt(ARRANGEMENTS.size());
                build(world, ARRANGEMENTS.get(3), stoneHolder, "minecraft:stone");
                BlockPos last = stoneHolder;
                context.waitFor(client -> !client.level.getBlockState(last).isAir());
                for (int i = 0; i < ARRANGEMENTS.size(); i++) {
                    Arrangement arrangement = ARRANGEMENTS.get(i);
                    float[] read = corners(context, leafAt(i));
                    if (!close(read, arrangement.corners())) {
                        throw new AssertionError("A leaf's underside over " + arrangement.name() + " takes occlusion "
                            + Arrays.toString(read) + " at its corners, where Bedrock's mesher gives "
                            + Arrays.toString(arrangement.corners()) + ".");
                    }
                }
                float[] stone = corners(context, stoneHolder);
                if (!close(stone, JAVAS_LOG_CORNER)) {
                    throw new AssertionError("A stone block's underside over two logs beside a corner of air takes "
                        + Arrays.toString(stone) + ", where Java's own occlusion gives "
                        + Arrays.toString(JAVAS_LOG_CORNER) + ".");
                }
                logLeaf = leafAt(3);
            }
            float[] javas = corners(context, logLeaf);
            if (!close(javas, JAVAS_LOG_CORNER)) {
                throw new AssertionError("Without Bedbug Vibrant a leaf's underside over two logs beside a corner of "
                    + "air takes " + Arrays.toString(javas) + ", where Java's smooth lighting gives "
                    + Arrays.toString(JAVAS_LOG_CORNER) + ".");
            }
        }
    }

    private static BlockPos leafAt(int index) {
        return new BlockPos(-14 + 4 * index, HEIGHT, 0);
    }

    private static void build(TestSingleplayerContext world, Arrangement arrangement, BlockPos at, String block) {
        world.getServer().runCommand("setblock " + at.getX() + " " + at.getY() + " " + at.getZ() + " " + block);
        arrangement.under().forEach(offset -> world.getServer().runCommand("setblock " + (at.getX() + offset[0])
            + " " + (at.getY() - 1) + " " + (at.getZ() + offset[1]) + " " + arrangement.block()));
    }

    private static boolean close(float[] read, float[] expected) {
        float[] sorted = read.clone();
        Arrays.sort(sorted);
        for (int i = 0; i < sorted.length; i++) {
            if (Math.abs(sorted[i] - expected[i]) > 1e-4F) return false;
        }
        return true;
    }

    /** The occlusion Sodium's smooth lighting gives each corner of the underside of the block at `pos`. */
    private static float[] corners(ClientGameTestContext context, BlockPos pos) {
        return context.computeOnClient(client -> {
            try {
                return sodiumCorners(client, pos);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError("Sodium's light pipeline could not be reached.", failure);
            }
        });
    }

    private static float[] sodiumCorners(Minecraft client, BlockPos pos) throws ReflectiveOperationException {
        String light = "net.caffeinemc.mods.sodium.client.model.light.";
        Class<?> access = Class.forName(light + "data.LightDataAccess");
        Class<?> cacheClass = Class.forName(light + "data.ArrayLightDataCache");
        Object cache = cacheClass.getConstructors()[0].newInstance(client.level);
        cacheClass.getMethod("reset", SectionPos.class).invoke(cache, SectionPos.of(pos));
        Class<?> faceClass = Class.forName(light + "smooth.AoFaceData");
        Constructor<?> make = faceClass.getDeclaredConstructor();
        make.setAccessible(true);
        Object face = make.newInstance();
        var init = faceClass.getMethod("initLightData", access, BlockPos.class, Direction.class, boolean.class);
        init.setAccessible(true);
        init.invoke(face, cache, pos, Direction.DOWN, true);
        java.lang.reflect.Field corners = faceClass.getField("ao");
        corners.setAccessible(true);
        return ((float[]) corners.get(face)).clone();
    }
}
