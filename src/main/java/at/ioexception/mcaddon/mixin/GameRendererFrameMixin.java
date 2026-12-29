package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.UnderwaterSky;
import at.ioexception.mcaddon.client.render.VibrantState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Moves on what Bedrock eases once per drawn frame, ahead of each frame of the world. */
@Mixin(GameRenderer.class)
public abstract class GameRendererFrameMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void mcaddon$frame(CallbackInfo info) {
        PlayerFog.frame();
        UnderwaterSky.frame(PlayerFog.frameSeconds());
        VibrantState.frame(Minecraft.getInstance());
    }
}
