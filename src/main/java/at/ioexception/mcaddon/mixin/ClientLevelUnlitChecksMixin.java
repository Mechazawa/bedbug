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
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Holds the checks of {@link UnlitBlockChecks} by chunk and hands them to the light engine after the
 * tick's light work, once the chunk's light is on. `update` switches a chunk's light on and then runs
 * the light engine, which lays the light the chunk arrived with over its sections, so a check handed
 * over after it works from that light on the next tick. A section that first held a block while the
 * light was off starts with no light at all, which the checks of its changed blocks do not reach, so
 * the chunk's sky and block light sources are spread again as a server spreads a new chunk's.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelUnlitChecksMixin implements UnlitBlockChecks {
    @Unique
    private final Long2ObjectOpenHashMap<LongOpenHashSet> mcaddonUnlitChecks = new Long2ObjectOpenHashMap<>();

    @Override
    public void mcaddon$checkOnceLit(BlockPos pos) {
        mcaddonUnlitChecks.computeIfAbsent(SectionPos.getZeroNode(SectionPos.blockToSectionCoord(pos.getX()),
            SectionPos.blockToSectionCoord(pos.getZ())), column -> new LongOpenHashSet()).add(pos.asLong());
    }

    @Inject(method = "update", at = @At("TAIL"))
    private void mcaddon$checkLitChunks(CallbackInfo info) {
        if (mcaddonUnlitChecks.isEmpty()) return;
        LevelLightEngine engine = ((ClientLevel) (Object) this).getChunkSource().getLightEngine();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        mcaddonUnlitChecks.long2ObjectEntrySet().removeIf(column -> {
            long zeroNode = column.getLongKey();
            if (!engine.lightOnInColumn(zeroNode)) return false;
            column.getValue().forEach(block -> engine.checkBlock(pos.set(block)));
            engine.propagateLightSources(new ChunkPos(SectionPos.x(zeroNode), SectionPos.z(zeroNode)));
            return true;
        });
    }

    @Inject(method = "unload", at = @At("HEAD"))
    private void mcaddon$forgetUnloaded(LevelChunk chunk, CallbackInfo info) {
        mcaddonUnlitChecks.remove(SectionPos.getZeroNode(chunk.getPos().x(), chunk.getPos().z()));
    }
}
