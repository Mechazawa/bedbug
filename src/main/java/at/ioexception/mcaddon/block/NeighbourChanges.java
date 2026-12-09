package at.ioexception.mcaddon.block;

import at.ioexception.mcaddon.script.surface.Blocks;
import at.ioexception.mcaddon.server.ServerHooks;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The neighbours of add-on blocks that changed during a server tick, handed to the blocks'
 * `onNeighborChanged` once the tick is over.
 *
 * A change is a block set to a different state. Each listening block gets one entry per side, in the
 * order the sides first changed, holding the state before the first change and after the last.
 */
public final class NeighbourChanges {
    /** Whether any registered block hears its neighbours, so a world with none pays nothing. */
    private static volatile boolean listening;

    private static final Map<ServerLevel, Map<BlockPos, Map<Direction, Change>>> PENDING = new LinkedHashMap<>();

    /** One side's change during the tick. */
    private static final class Change {
        final BlockState before;
        BlockState after;

        Change(BlockState before, BlockState after) {
            this.before = before;
            this.after = after;
        }

        JsonObject encode(Direction side) {
            JsonObject json = new JsonObject();
            String name = side.getName();
            json.addProperty("direction", Character.toUpperCase(name.charAt(0)) + name.substring(1));
            json.add("before", Blocks.permutationOf(before));
            json.add("after", Blocks.permutationOf(after));
            return json;
        }
    }

    private NeighbourChanges() {
    }

    static void listen() {
        listening = true;
    }

    /** Notes a block set to another state for every listening block beside it. */
    public static void changed(ServerLevel level, BlockPos position, BlockState before, BlockState after) {
        if (!listening || before == after || ServerHooks.scripts() == null || !level.getServer().isSameThread()) {
            return;
        }
        for (Direction side : Direction.values()) {
            BlockPos beside = position.relative(side);
            LevelChunk chunk = level.getChunkSource().getChunkNow(beside.getX() >> 4, beside.getZ() >> 4);
            if (chunk == null) continue;
            // The block beside looks back the opposite way to reach the one that changed.
            Direction towards = side.getOpposite();
            if (!(chunk.getBlockState(beside).getBlock() instanceof AddonBlock block)
                || !block.hearsNeighbour(towards)) {
                continue;
            }
            PENDING.computeIfAbsent(level, any -> new LinkedHashMap<>())
                .computeIfAbsent(beside, any -> new LinkedHashMap<>())
                .merge(towards, new Change(before, after), (first, last) -> {
                    first.after = last.after;
                    return first;
                });
        }
    }

    /** Hands every block that heard a change its changes, and forgets them. */
    public static void deliver() {
        if (PENDING.isEmpty()) return;
        Map<ServerLevel, Map<BlockPos, Map<Direction, Change>>> heard = new LinkedHashMap<>(PENDING);
        PENDING.clear();
        heard.forEach((level, blocks) -> blocks.forEach((position, sides) -> {
            if (!(level.getBlockState(position).getBlock() instanceof AddonBlock block)) return;
            JsonArray changes = new JsonArray();
            sides.forEach((side, change) -> changes.add(change.encode(side)));
            block.neighboursChanged(level, position, changes);
        }));
    }

    /** Forgets what a server that stopped heard. */
    public static void forget() {
        PENDING.clear();
    }
}
