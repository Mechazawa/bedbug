package at.ioexception.mcaddon.clientgametest.mixin;

import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The cloud cell the camera stood in when the cloud mesh was last built, wrapped round the texture. */
@Mixin(CloudRenderer.class)
public interface CloudRendererAccessor {
    @Accessor("prevCellX")
    int mcaddon$cellX();

    @Accessor("prevCellZ")
    int mcaddon$cellZ();
}
