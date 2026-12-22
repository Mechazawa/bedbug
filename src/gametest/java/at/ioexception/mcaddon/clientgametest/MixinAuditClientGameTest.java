package at.ioexception.mcaddon.clientgametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import org.spongepowered.asm.mixin.MixinEnvironment;

/**
 * Loads every class any mixin targets, so each injector is applied. A mixin whose target or injection
 * point a Minecraft version no longer has throws here, also for a class no other test reaches.
 */
@SuppressWarnings("UnstableApiUsage") // Fabric marks its client game test API experimental.
public class MixinAuditClientGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.runOnClient(client -> MixinEnvironment.getCurrentEnvironment().audit());
    }
}
