package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.clientgametest.Drawn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Counts the frames the heads-up display hands its boss bars, its chat and its scoreboard sidebar
 * to be drawn, which are drawn through overlays of their own rather than through one sprite.
 */
//? if >=26.2 {
@Mixin(net.minecraft.client.gui.Hud.class)
//?} else {
/*@Mixin(net.minecraft.client.gui.Gui.class)
*///?}
public abstract class HudPieceDrawMixin {
    @Inject(method = "extractBossOverlay", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/BossHealthOverlay;extractRenderState("
            + "Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
    private void mcaddon$recordBossBars(CallbackInfo info) {
        Drawn.recordPiece("boss_bar");
    }

    //? if >=26.4 {
    /*@Inject(method = "extractChat", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/ChatComponent;extractRenderState("
            + "Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;ILnet/minecraft/client/"
            + "gui/components/ChatComponent$DisplayMode;Z)V"))
    *///?} else {
    @Inject(method = "extractChat", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/ChatComponent;extractRenderState("
            + "Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;IIILnet/minecraft/client/"
            + "gui/components/ChatComponent$DisplayMode;Z)V"))
    //?}
    private void mcaddon$recordChat(CallbackInfo info) {
        Drawn.recordPiece("chat");
    }

    @Inject(method = "displayScoreboardSidebar", at = @At("HEAD"))
    private void mcaddon$recordSidebar(CallbackInfo info) {
        Drawn.recordPiece("sidebar");
    }
}
