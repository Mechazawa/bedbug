package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.registry.BiomeReplacements;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
//? if >=26.3 {
/*import com.llamalad7.mixinextras.sugar.Local;
*///?}
import com.mojang.datafixers.util.Pair;
import net.fabricmc.fabric.impl.biome.MultiNoiseSamplerHooks;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
//? if >=26.3 {
/*//? if >=26.4 {
/^import net.minecraft.world.level.biome.NoiseBiomeResolver;
^///?} else {
import net.minecraft.world.level.biome.BiomeResolver;
//?}
*///?}
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
//? if <26.3 {
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//?}

import java.util.stream.Stream;

/**
 * Puts the pack biomes `minecraft:replace_biomes` names in place of the vanilla biomes this source
 * picks, and lists them among its possible biomes so their features and structures are placed.
 */
@Mixin(MultiNoiseBiomeSource.class)
public abstract class MultiNoiseBiomeSourceMixin {
    @Unique
    private volatile BiomeReplacements resolvedReplacements;

    @Shadow
    protected abstract Climate.ParameterList<Holder<Biome>> parameters();

    @Unique
    private BiomeReplacements mcaddon$replacements() {
        BiomeReplacements replacements = resolvedReplacements;
        if (replacements == null) {
            replacements = BiomeReplacements.of(parameters().values().stream().map(Pair::getSecond));
            resolvedReplacements = replacements;
        }
        return replacements;
    }

    @ModifyReturnValue(method = "collectPossibleBiomes", at = @At("RETURN"))
    private Stream<Holder<Biome>> mcaddon$listReplacements(Stream<Holder<Biome>> listed) {
        return Stream.concat(listed, mcaddon$replacements().added());
    }

    //? if >=26.3 {
    /*@ModifyReturnValue(method = {"createResolver", "createResolverForChunk"}, at = @At("RETURN"))
    //? if >=26.4 {
    /^private NoiseBiomeResolver mcaddon$replace(NoiseBiomeResolver chosen,
        @Local(argsOnly = true) Climate.Sampler sampler) {
    ^///?} else {
    private BiomeResolver mcaddon$replace(BiomeResolver chosen, @Local(argsOnly = true) Climate.Sampler sampler) {
    //?}
        BiomeReplacements replacements = mcaddon$replacements();
        long seed = ((MultiNoiseSamplerHooks) (Object) sampler).fabric_getSeed();
        return (quartX, quartY, quartZ) ->
            replacements.at(chosen.getNoiseBiome(quartX, quartY, quartZ), quartX, quartZ, seed);
    }
    *///?} else {
    @Inject(method = "getNoiseBiome(IIILnet/minecraft/world/level/biome/Climate$Sampler;)Lnet/minecraft/core/Holder;",
        at = @At("RETURN"), cancellable = true)
    private void mcaddon$replace(int quartX, int quartY, int quartZ, Climate.Sampler sampler,
        CallbackInfoReturnable<Holder<Biome>> callback) {
        long seed = ((MultiNoiseSamplerHooks) (Object) sampler).fabric_getSeed();
        callback.setReturnValue(mcaddon$replacements().at(callback.getReturnValue(), quartX, quartZ, seed));
    }
    //?}
}
