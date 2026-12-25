package at.ioexception.mcaddon.clientgametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** The faces Sodium's mesher keeps for each leaf block it meshes, by the side each face looks to. */
public final class Meshed {
    private static final Map<BlockPos, Set<Direction>> LEAF_FACES = new ConcurrentHashMap<>();

    private Meshed() {
    }

    public static void leafFace(BlockPos pos, Direction face) {
        LEAF_FACES.compute(pos.immutable(), (at, faces) -> {
            Set<Direction> kept = faces == null ? EnumSet.noneOf(Direction.class) : EnumSet.copyOf(faces);
            kept.add(face);
            return kept;
        });
    }

    static void forget() {
        LEAF_FACES.clear();
    }

    static Set<Direction> leafFaces(BlockPos pos) {
        return LEAF_FACES.getOrDefault(pos, Set.of());
    }
}
