package at.ioexception.mcaddon.clientgametest.mixin;

import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The random walk block light flickers by, which a frame's lightmap reads. */
@Mixin(LightmapRenderStateExtractor.class)
public interface LightmapFlickerAccessor {
    @Accessor("blockLightFlicker")
    void mcaddon$setFlicker(float flicker);

    @Accessor("randomSource")
    RandomSource mcaddon$random();
}
