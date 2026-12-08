package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.WaterBiomes;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells `WaterBiomes` of every chunk whose biomes the server sends again, as `/fillbiome` does. */
@Mixin(ClientPacketListener.class)
public abstract class ChunkBiomesWaterMixin {
    @Inject(method = "handleChunksBiomes", at = @At("RETURN"))
    private void mcaddon$readBiomesAgain(ClientboundChunksBiomesPacket packet, CallbackInfo info) {
        packet.chunkBiomeData().forEach(data -> WaterBiomes.changed(data.pos().pack()));
    }
}
