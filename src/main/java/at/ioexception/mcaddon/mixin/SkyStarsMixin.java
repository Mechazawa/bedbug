package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.bedrock.StarField;
import at.ioexception.mcaddon.client.render.VibrantPack;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
*///?} else {
import com.mojang.blaze3d.buffers.GpuBuffer;
//?}
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws Bedrock's star field ({@link StarField}) while Bedbug Vibrant draws the sky, and Java's otherwise.
 * Java's own `buildStars` builds the second buffer, fed Bedrock's draws in place of its random source.
 */
@Mixin(SkyRenderer.class)
public abstract class SkyStarsMixin {
    /** Bedrock's draws while the second buffer is built, else null. */
    @Unique
    private static StarField.Draws draws;

    @Shadow
    private int starIndexCount;

    @Unique
    private GpuBuffer bedrockStars;

    @Unique
    private int bedrockStarIndices;

    @Shadow
    private GpuBuffer buildStars() {
        throw new AssertionError();
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void mcaddon$buildBedrockStars(CallbackInfo info) {
        int javaIndices = starIndexCount;
        draws = new StarField.Draws();
        try {
            bedrockStars = buildStars();
        } finally {
            draws = null;
        }
        bedrockStarIndices = starIndexCount;
        starIndexCount = javaIndices;
    }

    @WrapOperation(method = "buildStars",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextFloat()F"))
    private float mcaddon$position(RandomSource random, Operation<Float> original) {
        return draws == null ? original.call(random) : draws.position();
    }

    @WrapOperation(method = "buildStars",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;nextDouble()D"))
    private double mcaddon$turn(RandomSource random, Operation<Double> original) {
        return draws == null ? original.call(random) : draws.turn();
    }

    @ModifyExpressionValue(method = "renderStars",
        at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/SkyRenderer;starBuffer"))
    private GpuBuffer mcaddon$starBuffer(GpuBuffer java) {
        return VibrantPack.drawing() ? bedrockStars : java;
    }

    @ModifyExpressionValue(method = "renderStars",
        at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/SkyRenderer;starIndexCount:I"))
    private int mcaddon$starIndices(int java) {
        return VibrantPack.drawing() ? bedrockStarIndices : java;
    }

    @Inject(method = "close", at = @At("TAIL"))
    private void mcaddon$closeBedrockStars(CallbackInfo info) {
        bedrockStars.close();
    }
}
