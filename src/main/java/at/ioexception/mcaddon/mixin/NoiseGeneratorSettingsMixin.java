package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.platform.PlatformWorldgen;
import at.ioexception.mcaddon.registry.PackSurfaces;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
//? if >=26.3 {
/*import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
*///?} else {
import net.minecraft.world.level.levelgen.SurfaceRules;
//?}
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lays the surface rules of the pack biomes ahead of the dimension's own. */
@Mixin(NoiseGeneratorSettings.class)
public abstract class NoiseGeneratorSettingsMixin {
    //? if >=26.3 {
    /*@ModifyReturnValue(method = "materialRule", at = @At("RETURN"))
    private Holder<MaterialRule> mcaddon$packSurfaces(Holder<MaterialRule> original) {
        NoiseGeneratorSettings settings = (NoiseGeneratorSettings) (Object) this;
        MaterialRule around = PackSurfaces.around(original.value(), settings.seaLevel(),
            PlatformWorldgen.defaultBlock(settings));
        return around == original.value() ? original : Holder.direct(around);
    }
    *///?} else {
    @ModifyReturnValue(method = "surfaceRule", at = @At("RETURN"))
    private SurfaceRules.RuleSource mcaddon$packSurfaces(SurfaceRules.RuleSource original) {
        NoiseGeneratorSettings settings = (NoiseGeneratorSettings) (Object) this;
        return PackSurfaces.around(original, settings.seaLevel(), PlatformWorldgen.defaultBlock(settings));
    }
    //?}
}
