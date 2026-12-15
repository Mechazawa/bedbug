package at.ioexception.mcaddon.mixin;

//? if >=26 {
import at.ioexception.mcaddon.item.ItemLock;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The key swapping the two hands moves nothing while either holds a stack locked in its slot. The
 * client only asks, so the server alone decides.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ItemLockSwapMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handlePlayerAction", cancellable = true, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread"))
    private void mcaddon$keepLocked(ServerboundPlayerActionPacket packet, CallbackInfo info) {
        if (packet.getAction() == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND
            && (ItemLock.tryFrom(player.getItemInHand(InteractionHand.MAIN_HAND)) == ItemLock.SLOT
                || ItemLock.tryFrom(player.getItemInHand(InteractionHand.OFF_HAND)) == ItemLock.SLOT)) {
            info.cancel();
        }
    }
}
//?}
