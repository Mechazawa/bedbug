package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.server.ServerSession;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(MinecraftServer.class)
public abstract class MinecraftServerSessionMixin implements ServerSession.Holder {
    @Unique
    private final ServerSession mcaddonSession = new ServerSession();

    @Override
    public ServerSession mcaddon$session() {
        return mcaddonSession;
    }
}
