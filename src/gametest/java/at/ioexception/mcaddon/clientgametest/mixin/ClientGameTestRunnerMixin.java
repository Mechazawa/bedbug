package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.clientgametest.TestShard;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.impl.client.gametest.FabricClientGameTestRunner;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Runs only the client game test classes {@link TestShard} gives this client. */
@Mixin(value = FabricClientGameTestRunner.class, remap = false)
public abstract class ClientGameTestRunnerMixin {
    @Inject(method = "getTestToRun", at = @At("RETURN"), cancellable = true)
    private static void mcaddon$keepShard(
        CallbackInfoReturnable<List<EntrypointContainer<FabricClientGameTest>>> result) {
        result.setReturnValue(TestShard.keep(result.getReturnValue()));
    }
}
