package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.client.render.SkyPass;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The inverse projection and view rotation of the last frame the world was drawn with. */
@Mixin(value = SkyPass.class, remap = false)
public interface SkyPassAccessor {
    @Accessor("INVERSE_PROJECTION")
    static Matrix4f mcaddon$inverseProjection() {
        throw new AssertionError();
    }

    @Accessor("INVERSE_VIEW_ROTATION")
    static Matrix4f mcaddon$inverseViewRotation() {
        throw new AssertionError();
    }
}
