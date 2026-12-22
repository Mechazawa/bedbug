package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.clientgametest.ConnectStatuses;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps each line the connecting screen is given to show. */
@Mixin(ConnectScreen.class)
public class ConnectStatusMixin {
    @Inject(method = "updateStatus", at = @At("HEAD"))
    private void mcaddon$record(Component status, CallbackInfo info) {
        ConnectStatuses.add(status);
    }
}
