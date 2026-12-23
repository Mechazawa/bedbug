package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Iris's record of the sampler object bound to each texture unit. Without Iris nothing is applied. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.gl.IrisRenderSystem", remap = false)
public interface IrisSamplerRecordAccessor {
    @Accessor(value = "samplers", remap = false)
    static int[] mcaddon$samplers() {
        throw new AssertionError();
    }
}
