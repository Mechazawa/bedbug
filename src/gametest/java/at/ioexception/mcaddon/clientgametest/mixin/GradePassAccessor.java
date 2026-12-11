package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.client.render.GradePass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Sets when the colour grade last exposed a frame; nothing makes the next frame expose afresh. */
@Mixin(value = GradePass.class, remap = false)
public interface GradePassAccessor {
    @Accessor("lastExposed")
    static void mcaddon$setLastExposed(long nanos) {
        throw new AssertionError();
    }
}
