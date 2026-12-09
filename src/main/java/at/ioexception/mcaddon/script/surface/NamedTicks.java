package at.ioexception.mcaddon.script.surface;

import at.ioexception.mcaddon.block.AddonBlock;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.script.ScriptCoverage;
import at.ioexception.mcaddon.state.AddonState;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.graalvm.polyglot.HostAccess;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The named ticks scripts schedule on blocks, which reach the block's custom components through
 * `onNamedTick`.
 *
 * A tick belongs to the block that stood at its position when it was scheduled, as Java's own
 * scheduled block ticks do: once another block stands there the tick is forgotten. Its delay counts
 * down once a server tick while the block's chunk ticks blocks, so it waits while the chunk is
 * unloaded, and what is left of it is kept beside the world.
 */
public final class NamedTicks extends Surface {
    private static final String SECTION = "namedTicks";

    private final AddonState state;

    /** Every waiting tick, in the order it was scheduled, which is the order ticks due together fire. */
    private final List<Waiting> waiting = new ArrayList<>();

    /**
     * One waiting tick. `pack` is the header uuid of the pack whose script scheduled it, or null when
     * no frame named one. `scheduledAt` is the server tick it was scheduled in, which it does not
     * count down in.
     */
    private static final class Waiting {
        final String dimension;
        final BlockPos position;
        final String name;
        final String pack;
        final String block;
        int remaining;
        final int scheduledAt;

        Waiting(String dimension, BlockPos position, String name, String pack, String block, int remaining,
            int scheduledAt) {
            this.dimension = dimension;
            this.position = position;
            this.name = name;
            this.pack = pack;
            this.block = block;
            this.remaining = remaining;
            this.scheduledAt = scheduledAt;
        }

        boolean at(String otherDimension, BlockPos other) {
            return dimension.equals(otherDimension) && position.equals(other);
        }

        JsonObject encode() {
            JsonObject json = new JsonObject();
            json.addProperty("dimension", dimension);
            json.addProperty("x", position.getX());
            json.addProperty("y", position.getY());
            json.addProperty("z", position.getZ());
            json.addProperty("name", name);
            if (pack != null) json.addProperty("pack", pack);
            json.addProperty("block", block);
            json.addProperty("remaining", remaining);
            return json;
        }

        static Waiting decode(JsonObject json) {
            return new Waiting(json.get("dimension").getAsString(),
                new BlockPos(json.get("x").getAsInt(), json.get("y").getAsInt(), json.get("z").getAsInt()),
                json.get("name").getAsString(), json.has("pack") ? json.get("pack").getAsString() : null,
                json.get("block").getAsString(), json.get("remaining").getAsInt(), -1);
        }
    }

    public NamedTicks(MinecraftServer server, ScriptCoverage coverage, AddonState state) {
        super(server, coverage);
        this.state = state;
        JsonElement saved = state == null ? null : state.section(SECTION);
        if (saved != null && saved.isJsonArray()) {
            saved.getAsJsonArray().forEach(entry -> waiting.add(Waiting.decode(entry.getAsJsonObject())));
        }
    }

    /** Waits `delay` ticks at a block for the pack whose header uuid is `pack`. */
    @HostAccess.Export
    public void schedule(String dimension, int x, int y, int z, String name, int delay, String pack) {
        ServerLevel level = level(dimension);
        if (level == null) return;

        BlockPos position = new BlockPos(x, y, z);
        waiting.add(new Waiting(dimension, position, name, pack, blockId(level.getBlockState(position)), delay,
            server.getTickCount()));
        save();
    }

    /** The ticks the pack scheduled at a block, as `{eventName, tickDelay}` with the ticks left. */
    @HostAccess.Export
    public String scheduledBy(String dimension, int x, int y, int z, String pack) {
        JsonArray ticks = new JsonArray();
        standing(dimension, new BlockPos(x, y, z)).stream()
            .filter(tick -> Objects.equals(tick.pack, pack))
            .forEach(tick -> {
                JsonObject entry = new JsonObject();
                entry.addProperty("eventName", tick.name);
                entry.addProperty("tickDelay", tick.remaining);
                ticks.add(entry);
            });
        return ticks.toString();
    }

    /** How many ticks every pack scheduled at a block. */
    @HostAccess.Export
    public int count(String dimension, int x, int y, int z) {
        return standing(dimension, new BlockPos(x, y, z)).size();
    }

    @HostAccess.Export
    public boolean has(String dimension, int x, int y, int z, String name) {
        return standing(dimension, new BlockPos(x, y, z)).stream().anyMatch(tick -> tick.name.equals(name));
    }

    /** Removes the ticks of that name at a block, whichever pack scheduled them. */
    @HostAccess.Export
    public void remove(String dimension, int x, int y, int z, String name) {
        BlockPos position = new BlockPos(x, y, z);
        if (waiting.removeIf(tick -> tick.at(dimension, position) && tick.name.equals(name))) save();
    }

    /**
     * Counts every tick down once and raises the ones that are due, in the order they were scheduled.
     *
     * A tick is raised whatever the block makes of it: one whose custom components answer no
     * `onNamedTick` is spent all the same.
     */
    public void tick() {
        if (waiting.isEmpty()) return;

        List<Waiting> due = new ArrayList<>();
        int now = server.getTickCount();
        waiting.removeIf(tick -> {
            ServerLevel level = level(tick.dimension);
            if (level == null || !level.shouldTickBlocksAt(Platform.chunkKey(tick.position.getX() >> 4,
                tick.position.getZ() >> 4))) {
                return false;
            }
            if (!blockId(level.getBlockState(tick.position)).equals(tick.block)) return true;
            if (tick.scheduledAt == now || !Platform.ticksRunNormally(level)) return false;
            if (--tick.remaining > 0) return false;
            due.add(tick);
            return true;
        });
        save();

        due.forEach(tick -> {
            ServerLevel level = level(tick.dimension);
            if (level.getBlockState(tick.position).getBlock() instanceof AddonBlock block) {
                block.namedTick(level, tick.position, tick.name, tick.pack);
            }
        });
    }

    /**
     * The ticks waiting at a block that still belong to the block standing there, after forgetting
     * those that belonged to a block since replaced.
     */
    private List<Waiting> standing(String dimension, BlockPos position) {
        ServerLevel level = level(dimension);
        if (level == null) return List.of();
        String block = blockId(level.getBlockState(position));
        if (waiting.removeIf(tick -> tick.at(dimension, position) && !tick.block.equals(block))) save();
        return waiting.stream().filter(tick -> tick.at(dimension, position)).toList();
    }

    private static String blockId(BlockState state) {
        Block block = state.getBlock();
        return BuiltInRegistries.BLOCK.getKey(block).toString();
    }

    private void save() {
        if (state == null) return;
        JsonArray saved = new JsonArray();
        waiting.forEach(tick -> saved.add(tick.encode()));
        state.setSection(SECTION, saved.isEmpty() ? null : saved);
    }
}
