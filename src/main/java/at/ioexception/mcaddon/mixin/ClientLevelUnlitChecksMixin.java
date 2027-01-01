package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.UnlitBlockChecks;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Holds the checks of {@link UnlitBlockChecks} by chunk and hands them to the light engine after the
 * tick's light work, once the light of the chunk and of every loaded chunk round it is on. `update`
 * switches a chunk's light on and then runs the light engine, which lays the light the chunk arrived
 * with over its sections, so a check handed over after it works from that light on the next tick. A
 * section that first held a block while the light was off starts with no light at all, which the
 * checks of its changed blocks do not reach, so the sky and block light sources of the chunk and of
 * the loaded chunks round it are spread again as a server spreads a new chunk's. A neighbour lit later
 * fills its open sky without spreading it, so the chunk waits for its neighbours, or the light from
 * across the edge never reaches it.
 *
 * Nothing is handed over while light updates from the server are still queued. A chunk can read as lit
 * before its queued update has told the light engine which of its sections hold blocks, and spreading
 * the sources of such a section makes the light engine throw.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelUnlitChecksMixin implements UnlitBlockChecks {
    @Unique
    private final Long2ObjectOpenHashMap<LongOpenHashSet> mcaddonUnlitChecks = new Long2ObjectOpenHashMap<>();

    @Shadow
    @Final
    private Deque<Runnable> lightUpdateQueue;

    @Override
    public void mcaddon$checkOnceLit(BlockPos pos) {
        mcaddonUnlitChecks.computeIfAbsent(SectionPos.getZeroNode(SectionPos.blockToSectionCoord(pos.getX()),
            SectionPos.blockToSectionCoord(pos.getZ())), column -> new LongOpenHashSet()).add(pos.asLong());
    }

    @Inject(method = "update", at = @At("TAIL"))
    private void mcaddon$checkLitChunks(CallbackInfo info) {
        if (mcaddonUnlitChecks.isEmpty() || !lightUpdateQueue.isEmpty()) return;
        ClientLevel level = (ClientLevel) (Object) this;
        LevelLightEngine engine = level.getChunkSource().getLightEngine();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        mcaddonUnlitChecks.long2ObjectEntrySet().removeIf(column -> {
            int chunkX = SectionPos.x(column.getLongKey());
            int chunkZ = SectionPos.z(column.getLongKey());
            List<ChunkPos> around = new ArrayList<>();
            for (int x = chunkX - 1; x <= chunkX + 1; x++) {
                for (int z = chunkZ - 1; z <= chunkZ + 1; z++) {
                    if (!level.getChunkSource().hasChunk(x, z)) continue;
                    if (!engine.lightOnInColumn(SectionPos.getZeroNode(x, z))) return false;
                    around.add(new ChunkPos(x, z));
                }
            }
            column.getValue().forEach(block -> engine.checkBlock(pos.set(block)));
            around.forEach(engine::propagateLightSources);
            return true;
        });
    }

    @Inject(method = "unload", at = @At("HEAD"))
    private void mcaddon$forgetUnloaded(LevelChunk chunk, CallbackInfo info) {
        mcaddonUnlitChecks.remove(SectionPos.getZeroNode(chunk.getPos().x(), chunk.getPos().z()));
    }
}
