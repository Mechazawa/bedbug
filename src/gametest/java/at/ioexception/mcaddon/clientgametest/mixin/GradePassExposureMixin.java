package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.client.render.GradePass;
import at.ioexception.mcaddon.clientgametest.VibrantShaders;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Holds the colour grade's adapted average where it stands while a test asks for it: no time passes for it. */
@Mixin(value = GradePass.class, remap = false)
public abstract class GradePassExposureMixin {
    @ModifyVariable(method = "expose", at = @At("LOAD"), name = "seconds")
    private static float mcaddon$holdExposure(float seconds) {
        return VibrantShaders.heldExposure ? 0 : seconds;
    }
}
