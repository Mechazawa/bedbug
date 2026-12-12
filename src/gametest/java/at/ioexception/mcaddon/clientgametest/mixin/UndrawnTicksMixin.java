package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.clientgametest.UndrawnTicks;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Leaves the frame out of a client tick while {@link UndrawnTicks} asks for that. */
@Mixin(Minecraft.class)
public abstract class UndrawnTicksMixin {
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/Minecraft;renderFrame(Z)V"))
    private void mcaddon$leaveFrameOut(Minecraft client, boolean advance, Operation<Void> original) {
        if (!UndrawnTicks.undrawn) original.call(client, advance);
    }
}
