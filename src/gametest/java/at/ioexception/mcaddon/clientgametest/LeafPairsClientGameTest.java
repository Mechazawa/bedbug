package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * While Bedbug Vibrant draws, two touching leaves keep one face between them, as Bedrock's mesher does
 * (FINDINGS-RE 113.4 and 114.4, read from the Bedrock client 1.26.65.1): the +x face of the leaf with
 * the lower x, the +z face of the leaf with the lower z and the -y face of the upper leaf, and only
 * while each leaf has a neighbour that leaves a face open, glass counting as open and stone as closed.
 * Java draws both faces of every pair.
 *
 * Each arrangement stands in the air high over the stage. The test reads the faces Sodium meshes for
 * each leaf (`Meshed`), with the pack and without it.
 */
public final class LeafPairsClientGameTest implements FabricClientGameTest {
    private static final int HEIGHT = Stage.FLOOR + 12;
    private static final String OAK = "oak_leaves[persistent=true]";
    private static final String BIRCH = "birch_leaves[persistent=true]";
    private static final Set<Direction> ALL = EnumSet.allOf(Direction.class);

    /** Blocks by offset, and the faces Bedrock and Java mesh for each leaf, or only their sums. */
    private record Arrangement(String name, Map<BlockPos, String> blocks, Map<BlockPos, Set<Direction>> bedrock,
        int bedrockFaces, int javaFaces) {
    }

    private static final List<Arrangement> ARRANGEMENTS = List.of(
        new Arrangement("an oak leaf west of a birch leaf", Map.of(at(0, 0, 0), OAK, at(1, 0, 0), BIRCH),
            Map.of(at(0, 0, 0), ALL, at(1, 0, 0), without(Direction.WEST)), 11, 12),
        new Arrangement("a leaf north of a leaf", Map.of(at(0, 0, 0), OAK, at(0, 0, 1), OAK),
            Map.of(at(0, 0, 0), ALL, at(0, 0, 1), without(Direction.NORTH)), 11, 12),
        new Arrangement("a leaf under a leaf", Map.of(at(0, 0, 0), OAK, at(0, 1, 0), OAK),
            Map.of(at(0, 0, 0), without(Direction.UP), at(0, 1, 0), ALL), 11, 12),
        new Arrangement("a cube of eight leaves", cube(), Map.of(), 36, 48),
        new Arrangement("a leaf west of glass", Map.of(at(0, 0, 0), OAK, at(1, 0, 0), "glass"),
            Map.of(at(0, 0, 0), ALL), 6, 6),
        new Arrangement("a pair whose east leaf glass closes in", closedIn("glass"),
            Map.of(at(0, 0, 0), ALL, at(1, 0, 0), without(Direction.WEST)), 11, 12),
        new Arrangement("a pair whose east leaf stone closes in", closedIn("stone"),
            Map.of(at(0, 0, 0), without(Direction.EAST), at(1, 0, 0), Set.of()), 5, 7));

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            try (VibrantShaders _ = VibrantShaders.choose(context)) {
                Stage.build(context, world, "spectator");
                for (int i = 0; i < ARRANGEMENTS.size(); i++) {
                    BlockPos origin = origin(i);
                    ARRANGEMENTS.get(i).blocks().forEach((offset, block) -> world.getServer().runCommand("setblock "
                        + (origin.getX() + offset.getX()) + " " + (origin.getY() + offset.getY()) + " "
                        + (origin.getZ() + offset.getZ()) + " " + block));
                }
                mesh(context, world);
                for (int i = 0; i < ARRANGEMENTS.size(); i++) {
                    Arrangement arrangement = ARRANGEMENTS.get(i);
                    BlockPos origin = origin(i);
                    arrangement.bedrock().forEach((offset, faces) -> {
                        Set<Direction> meshed = Meshed.leafFaces(origin.offset(offset));
                        Assert.that(meshed.equals(faces), () -> "In " + arrangement.name() + " Sodium meshes the "
                            + "faces " + meshed + " of the leaf at " + offset + ", where Bedrock keeps " + faces + ".");
                    });
                    int faces = faces(arrangement, origin);
                    Assert.that(faces == arrangement.bedrockFaces(), () -> "With Bedbug Vibrant " + arrangement.name()
                        + " meshes " + faces + " leaf faces, where Bedrock draws " + arrangement.bedrockFaces() + ".");
                }
            }
            mesh(context, world);
            for (int i = 0; i < ARRANGEMENTS.size(); i++) {
                Arrangement arrangement = ARRANGEMENTS.get(i);
                int faces = faces(arrangement, origin(i));
                Assert.that(faces == arrangement.javaFaces(), () -> "Without Bedbug Vibrant " + arrangement.name()
                    + " meshes " + faces + " leaf faces, where Java draws " + arrangement.javaFaces() + ".");
            }
        }
    }

    /** Meshes every section again and waits until Sodium has built them, with `Meshed` emptied first. */
    private static void mesh(ClientGameTestContext context, TestSingleplayerContext world) {
        Worlds.waitForChunks(world);
        context.waitTicks(5);
        Meshed.forget();
        context.runOnClient(PlatformRender::rebuildSections);
        Worlds.waitForChunks(world);
        context.waitTicks(10);
    }

    private static int faces(Arrangement arrangement, BlockPos origin) {
        return arrangement.blocks().keySet().stream()
            .mapToInt(offset -> Meshed.leafFaces(origin.offset(offset)).size()).sum();
    }

    private static BlockPos origin(int index) {
        return new BlockPos(-24 + 7 * index, HEIGHT, 0);
    }

    private static BlockPos at(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    private static Set<Direction> without(Direction face) {
        Set<Direction> faces = EnumSet.allOf(Direction.class);
        faces.remove(face);
        return faces;
    }

    private static Map<BlockPos, String> cube() {
        Map<BlockPos, String> blocks = new java.util.HashMap<>();
        BlockPos.betweenClosed(0, 0, 0, 1, 1, 1).forEach(pos -> blocks.put(pos.immutable(), OAK));
        return blocks;
    }

    /** A leaf west of a leaf whose five other sides `block` covers. */
    private static Map<BlockPos, String> closedIn(String block) {
        Map<BlockPos, String> blocks = new java.util.HashMap<>(Map.of(at(0, 0, 0), OAK, at(1, 0, 0), OAK));
        for (Direction side : Direction.values()) {
            if (side != Direction.WEST) blocks.put(at(1, 0, 0).relative(side), block);
        }
        return blocks;
    }
}
