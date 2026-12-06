package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Hands the client's sky and fog colours to the sky scattering on their way out of the probe the
 * camera reads every environment attribute through. Before 26 there is no such class.
 */
@Pseudo
@Mixin(targets = "net.minecraft.world.attribute.EnvironmentAttributeProbe")
public abstract class EnvironmentAttributeProbeMixin {
    //? if >=26 {
    @org.spongepowered.asm.mixin.Shadow
    private net.minecraft.world.level.Level level;
    @org.spongepowered.asm.mixin.Shadow
    private net.minecraft.world.phys.Vec3 position;

    @org.spongepowered.asm.mixin.injection.Inject(method = "getValue",
        at = @org.spongepowered.asm.mixin.injection.At("RETURN"), cancellable = true)
    private <V> void mcaddon$scatterSky(net.minecraft.world.attribute.EnvironmentAttribute<V> attribute,
        float partialTicks, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<V> info) {
        V java = info.getReturnValue();
        V drawn = at.ioexception.mcaddon.client.render.SkyScattering.over(
            (net.minecraft.world.attribute.EnvironmentAttributeProbe) (Object) this, attribute, level, position,
            partialTicks, java);
        if (drawn != java) info.setReturnValue(drawn);
    }
    //?}
}
