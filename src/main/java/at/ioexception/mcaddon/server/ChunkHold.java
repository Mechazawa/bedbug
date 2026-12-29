package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.server.level.ServerLevel;

import java.util.Map;

/**
 * One reason a chunk stays loaded and ticking while this mod holds it, apart from every other.
 *
 * Each reason is a ticket type of its own, because the game keeps one ticket of a type on a
 * chunk, and letting go of a type shared with something else would let go of that too. For the
 * same reason the holds of one reason on a chunk are counted, and the ticket goes with the last
 * of them. None is the ticket `/forceload` uses: that one is shared with the game, a game test and
 * every data pack, and is written into the saved world, so a server that stopped while a chunk was
 * held would keep it loaded for good. These are forgotten when the server stops.
 */
public final class ChunkHold {
    /** Holds a chunk for an add-on entity that ticks the world around it. */
    public static final ChunkHold HELD = new ChunkHold("mcaddon_held");

    /** Chunks a ticket covers around the one it names, matching what a forced chunk gets. */
    private static final int RADIUS = 2;

    private final Map<ServerLevel, it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap> holds =
        java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    //? if >=26 {
    private final net.minecraft.server.level.TicketType type;
    //?} else {
    /*private final net.minecraft.server.level.TicketType<net.minecraft.world.level.ChunkPos> type;
    *///?}

    public ChunkHold(String name) {
        //? if >=26 {
        type = new net.minecraft.server.level.TicketType(net.minecraft.server.level.TicketType.NO_TIMEOUT,
            net.minecraft.server.level.TicketType.FLAG_LOADING
                | net.minecraft.server.level.TicketType.FLAG_SIMULATION);
        //?} else {
        /*type = net.minecraft.server.level.TicketType.create(name,
            java.util.Comparator.comparingLong(net.minecraft.world.level.ChunkPos::toLong));
        *///?}
    }

    /** Keeps one chunk loaded and ticking until it is let go of again. */
    public void hold(ServerLevel level, net.minecraft.world.level.ChunkPos at) {
        if (counts(level).addTo(Platform.chunkKey(at.x(), at.z()), 1) > 0) return;
        //? if >=26 {
        level.getChunkSource().addTicketWithRadius(type, at, RADIUS);
        //?} else {
        /*level.getChunkSource().addRegionTicket(type, at, RADIUS, at);
        *///?}
    }

    /** Lets go of a held chunk, which loads and ticks on its own terms again. */
    public void release(ServerLevel level, net.minecraft.world.level.ChunkPos at) {
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap counts = counts(level);
        long key = Platform.chunkKey(at.x(), at.z());
        int before = counts.addTo(key, -1);
        if (before > 1) return;
        counts.remove(key);
        if (before < 1) return;
        //? if >=26 {
        level.getChunkSource().removeTicketWithRadius(type, at, RADIUS);
        //?} else {
        /*level.getChunkSource().removeRegionTicket(type, at, RADIUS, at);
        *///?}
    }

    private it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap counts(ServerLevel level) {
        return holds.computeIfAbsent(level, ignored -> new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap());
    }

    public boolean holds(ServerLevel level, net.minecraft.world.level.ChunkPos at) {
        //? if >=26 {
        return level.getDataStorage().computeIfAbsent(net.minecraft.world.level.TicketStorage.TYPE)
            .getTickets(at.pack()).stream().anyMatch(ticket -> ticket.getType() == type);
        //?} else {
        /*return level.getChunkSource().chunkMap.getDistanceManager().getTicketDebugString(at.toLong())
            .contains(type.toString());
        *///?}
    }
}
