package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Marks the fire on a burning entity for the Bedbug Vibrant pack, which draws it as Bedrock does: an
 * alpha tested actor in the G-buffer, lit and glowing whole, with a roughness of one (FINDINGS-RE 84.3).
 * Java draws it in the same render type as an entity, so its vertex colour carries an alpha of 254, which
 * `gbuffer_fragment.glsl` tells it by.
 */
@Pseudo
@Mixin(targets = "net.minecraft.client.renderer.feature.FlameFeatureRenderer")
public abstract class FlameMarkMixin {
    //? if >=26.2 {
    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "fireVertex",
        at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;setColor(I)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private static int mcaddon$markFlame(int colour) {
        return at.ioexception.mcaddon.client.render.VibrantPack.drawing() ? colour & 0xFEFFFFFF : colour;
    }
    //?}
}
