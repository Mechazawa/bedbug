package at.ioexception.mcaddon.clientgametest.mixin;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The game renderer's lightmap extractor, which it gives no getter for. */
@Mixin(GameRenderer.class)
public interface LightmapExtractorAccessor {
    @Accessor("lightmapRenderStateExtractor")
    LightmapRenderStateExtractor mcaddon$lightmapExtractor();
}
