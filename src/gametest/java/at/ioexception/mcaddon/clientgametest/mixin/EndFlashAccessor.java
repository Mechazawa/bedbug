package at.ioexception.mcaddon.clientgametest.mixin;

import net.minecraft.client.renderer.EndFlashState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Sets how bright the End flash is and where it stands, which the End's clock otherwise decides. */
@Mixin(EndFlashState.class)
public interface EndFlashAccessor {
    @Accessor("intensity")
    void mcaddon$setIntensity(float intensity);

    @Accessor("oldIntensity")
    void mcaddon$setOldIntensity(float intensity);

    @Accessor("xAngle")
    void mcaddon$setXAngle(float degrees);

    @Accessor("yAngle")
    void mcaddon$setYAngle(float degrees);
}
