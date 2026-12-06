package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.bedrock.hud.WaypointPicture;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
//? if >=26.4 {
/*import net.minecraft.client.gui.GuiPipeline;
*///?} elif >=26.3 {
/*import com.mojang.renderpearl.api.pipeline.RenderPipeline;
*///?} else {
import com.mojang.blaze3d.pipeline.RenderPipeline;
//?}
import net.minecraft.client.gui.GuiGraphicsExtractor;
//? if >=26.2 {
import net.minecraft.client.gui.contextualbar.LocatorBar;
//?} else {
/*import net.minecraft.client.gui.contextualbar.LocatorBarRenderer;
*///?}
import net.minecraft.resources.Identifier;
import net.minecraft.world.waypoints.TrackedWaypoint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Draws a waypoint whose style is a {@link WaypointPicture} with the add-on's image, in the middle of
 * the dot's square, tinted by the colour the waypoint states and untinted where it states none.
 */
//? if >=26.2 {
@Mixin(LocatorBar.class)
//?} else {
/*@Mixin(LocatorBarRenderer.class)
*///?}
public abstract class LocatorBarPictureMixin {
    //? if >=26.4 {
    /*@WrapOperation(method = "lambda$extractRenderState$1", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lnet/minecraft/client/gui/GuiPipeline;"
            + "Lnet/minecraft/resources/Identifier;IIIII)V"))
    private void mcaddon$drawPicture(GuiGraphicsExtractor graphics, GuiPipeline pipeline, Identifier sprite,
        int left, int top, int width, int height, int colour, Operation<Void> blit,
        @Local(argsOnly = true) TrackedWaypoint waypoint) {
    *///?} elif >=26.3 {
    /*@WrapOperation(method = "lambda$extractRenderState$1", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite("
            + "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V"))
    private void mcaddon$drawPicture(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite,
        int left, int top, int width, int height, int colour, Operation<Void> blit,
        @Local(argsOnly = true) TrackedWaypoint waypoint) {
    *///?} else {
    @WrapOperation(method = "lambda$extractRenderState$1", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite("
            + "Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V"))
    private void mcaddon$drawPicture(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite,
        int left, int top, int width, int height, int colour, Operation<Void> blit,
        @Local(argsOnly = true) TrackedWaypoint waypoint) {
    //?}
        WaypointPicture picture = WaypointPicture.tryFrom(waypoint.icon().style.identifier());
        if (picture == null) {
            blit.call(graphics, pipeline, sprite, left, top, width, height, colour);
            return;
        }

        int across = picture.across(width);
        int down = picture.down(height);
        if (across <= 0 || down <= 0) return;
        graphics.blit(pipeline, picture.image(), left + (width - across) / 2, top + (height - down) / 2, 0F, 0F,
            across, down, across, down, 0xFF000000 | waypoint.icon().color.orElse(0xFFFFFF));
    }
}
