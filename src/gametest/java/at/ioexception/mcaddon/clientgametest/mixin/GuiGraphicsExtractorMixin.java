package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.clientgametest.Drawn;
//? if >=26.4 {
/*import net.minecraft.client.gui.GuiPipeline;
*///?} elif >=26.3 {
/*import com.mojang.renderpearl.api.pipeline.RenderPipeline;
*///?} else {
import com.mojang.blaze3d.pipeline.RenderPipeline;
//?}
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Writes down every sprite the heads-up display asks to draw at its own size, which is the call the
 * crosshair, the hotbar, each heart, each piece of food and the experience bar are drawn with, and
 * tinted, which is the call a locator bar dot is drawn with. Also every image drawn from a texture of
 * its own with its size, every item icon, every rectangle filled across the whole screen, every line of text and every
 * mob drawn into the display.
 */
@Mixin(GuiGraphicsExtractor.class)
public abstract class GuiGraphicsExtractorMixin {
    //? if >=26.4 {
    /*@Inject(method = "blitSprite(Lnet/minecraft/client/gui/GuiPipeline;"
        + "Lnet/minecraft/resources/Identifier;IIII)V", at = @At("HEAD"))
    private void mcaddon$recordSprite(GuiPipeline pipeline, Identifier sprite, int x, int y, int width, int height,
        CallbackInfo info) {
    *///?} elif >=26.3 {
    /*@Inject(method = "blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;"
        + "Lnet/minecraft/resources/Identifier;IIII)V", at = @At("HEAD"))
    private void mcaddon$recordSprite(RenderPipeline pipeline, Identifier sprite, int x, int y, int width, int height,
        CallbackInfo info) {
    *///?} else {
    @Inject(method = "blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;"
        + "Lnet/minecraft/resources/Identifier;IIII)V", at = @At("HEAD"))
    private void mcaddon$recordSprite(RenderPipeline pipeline, Identifier sprite, int x, int y, int width, int height,
        CallbackInfo info) {
    //?}
        Drawn.record(sprite);
    }

    //? if >=26.4 {
    /*@Inject(method = "blitSprite(Lnet/minecraft/client/gui/GuiPipeline;"
        + "Lnet/minecraft/resources/Identifier;IIIII)V", at = @At("HEAD"))
    private void mcaddon$recordTintedSprite(GuiPipeline pipeline, Identifier sprite, int x, int y, int width,
        int height, int colour, CallbackInfo info) {
    *///?} elif >=26.3 {
    /*@Inject(method = "blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;"
        + "Lnet/minecraft/resources/Identifier;IIIII)V", at = @At("HEAD"))
    private void mcaddon$recordTintedSprite(RenderPipeline pipeline, Identifier sprite, int x, int y, int width,
        int height, int colour, CallbackInfo info) {
    *///?} else {
    @Inject(method = "blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;"
        + "Lnet/minecraft/resources/Identifier;IIIII)V", at = @At("HEAD"))
    private void mcaddon$recordTintedSprite(RenderPipeline pipeline, Identifier sprite, int x, int y, int width,
        int height, int colour, CallbackInfo info) {
    //?}
        Drawn.record(sprite);
    }

    //? if >=26.4 {
    /*@Inject(method = "blit(Lnet/minecraft/client/gui/GuiPipeline;"
        + "Lnet/minecraft/resources/Identifier;IIFFIIIII)V", at = @At("HEAD"))
    private void mcaddon$recordImage(GuiPipeline pipeline, Identifier texture, int x, int y, float u, float v,
        int width, int height, int textureWidth, int textureHeight, int colour, CallbackInfo info) {
    *///?} elif >=26.3 {
    /*@Inject(method = "blit(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;"
        + "Lnet/minecraft/resources/Identifier;IIFFIIIII)V", at = @At("HEAD"))
    private void mcaddon$recordImage(RenderPipeline pipeline, Identifier texture, int x, int y, float u, float v,
        int width, int height, int textureWidth, int textureHeight, int colour, CallbackInfo info) {
    *///?} else {
    @Inject(method = "blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;"
        + "Lnet/minecraft/resources/Identifier;IIFFIIIII)V", at = @At("HEAD"))
    private void mcaddon$recordImage(RenderPipeline pipeline, Identifier texture, int x, int y, float u, float v,
        int width, int height, int textureWidth, int textureHeight, int colour, CallbackInfo info) {
    //?}
        Drawn.recordImage(texture, width, height);
    }

    @Inject(method = "blit(Lnet/minecraft/resources/Identifier;IIIIFFFF)V", at = @At("HEAD"))
    private void mcaddon$recordStretchedImage(Identifier texture, int left, int top, int right, int bottom,
        float u0, float u1, float v0, float v1, CallbackInfo info) {
        Drawn.recordImage(texture, right - left, bottom - top);
    }

    @Inject(method = "item(Lnet/minecraft/world/item/ItemStack;II)V", at = @At("HEAD"))
    private void mcaddon$recordItem(net.minecraft.world.item.ItemStack stack, int x, int y, CallbackInfo info) {
        Drawn.record(Drawn.item(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem())));
    }

    @Inject(method = "fill(IIIII)V", at = @At("HEAD"))
    private void mcaddon$recordFill(int left, int top, int right, int bottom, int argb, CallbackInfo info) {
        GuiGraphicsExtractor graphics = (GuiGraphicsExtractor) (Object) this;
        if (left <= 0 && top <= 0 && right >= graphics.guiWidth() && bottom >= graphics.guiHeight()) {
            Drawn.recordScreenFill(argb);
        }
    }

    @Inject(method = "entity", at = @At("HEAD"))
    private void mcaddon$recordEntity(CallbackInfo info) {
        Drawn.recordEntity();
    }

    @Inject(method = "text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V", at = @At("HEAD"))
    private void mcaddon$recordText(net.minecraft.client.gui.Font font, String line, int x, int y, int argb,
        boolean shadow, CallbackInfo info) {
        Drawn.recordText(line);
    }
}
