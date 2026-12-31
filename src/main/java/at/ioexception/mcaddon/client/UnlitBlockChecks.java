package at.ioexception.mcaddon.client;

import net.minecraft.core.BlockPos;

/**
 * A client level's light checks for blocks that changed in a chunk whose light the client had not
 * switched on yet. The client switches a chunk's light on from a queue it works through over several
 * ticks, and its light engine drops a check in a column whose light is off. A server sends light
 * updates only for the chunks at the edge of what a player tracks and leaves the rest to the client,
 * so a block set in such a chunk between its arrival and its light going on (a structure built where
 * a player has just been teleported) leaves light the client never corrects: a whole section can read
 * sky light 0 under the open sky. The level checks each such block again once the chunk's light is on.
 */
public interface UnlitBlockChecks {
    void mcaddon$checkOnceLit(BlockPos pos);
}
