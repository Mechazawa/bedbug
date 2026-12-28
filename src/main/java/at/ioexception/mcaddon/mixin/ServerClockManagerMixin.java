package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Hands every change Java makes to one of its world clocks outside its own tick to the script
 * surface: a command, a script, a game test environment and waking from sleep all go through
 * `modifyClock`. Before 26 there is no such class.
 */
@Pseudo
@Mixin(targets = "net.minecraft.world.clock.ServerClockManager")
public abstract class ServerClockManagerMixin {
    //? if >=26 {
    @org.spongepowered.asm.mixin.Shadow
    private net.minecraft.server.MinecraftServer server;

    @org.spongepowered.asm.mixin.Unique
    private long mcaddonTicksBefore;

    @org.spongepowered.asm.mixin.Unique
    private boolean mcaddonPausedBefore;

    @org.spongepowered.asm.mixin.injection.Inject(method = "modifyClock",
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
    private void mcaddon$readBefore(net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> clock,
        java.util.function.Consumer<?> change, org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        net.minecraft.world.clock.ServerClockManager self =
            (net.minecraft.world.clock.ServerClockManager) (Object) this;
        mcaddonTicksBefore = at.ioexception.mcaddon.platform.Platform.clockTicks(self, clock);
        mcaddonPausedBefore = at.ioexception.mcaddon.platform.Platform.clockPaused(self, clock);
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "modifyClock",
        at = @org.spongepowered.asm.mixin.injection.At("TAIL"))
    private void mcaddon$hearChange(net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> clock,
        java.util.function.Consumer<?> change, org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        if (server != null) {
            at.ioexception.mcaddon.script.surface.Clocks.javaChanged(server, clock, mcaddonTicksBefore,
                mcaddonPausedBefore);
        }
    }
    //?}
}
