package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.UnderwaterLight;
import at.ioexception.mcaddon.client.render.WaterLight;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells `WaterLight` and `UnderwaterLight` of every section whose light the client's light engine
 * changed, which it marks for meshing through the level renderer and not through `ClientLevel`. Both
 * forget the sections around it too, since a level in water comes from paths across sections.
 */
@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheWaterMixin {
    @Inject(method = "onLightUpdate", at = @At("HEAD"))
    private void mcaddon$readWaterLightAgain(LightLayer layer, SectionPos section, CallbackInfo info) {
        WaterLight.changedAround(section.x(), section.y(), section.z());
        UnderwaterLight.changed(section.x(), section.y(), section.z());
    }
}
