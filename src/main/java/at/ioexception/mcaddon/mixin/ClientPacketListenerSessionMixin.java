package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.ClientSession;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerSessionMixin implements ClientSession.Holder {
    @Unique
    private final ClientSession mcaddonSession = new ClientSession();

    @Override
    public ClientSession mcaddon$session() {
        return mcaddonSession;
    }
}
