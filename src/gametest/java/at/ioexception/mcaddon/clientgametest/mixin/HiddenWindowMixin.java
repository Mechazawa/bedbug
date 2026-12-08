package at.ioexception.mcaddon.clientgametest.mixin;

//? if >=26.3 {
/*import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/^* Opens the test client's window hidden, so a run never takes the desktop's focus. ^/
@Mixin(Window.class)
public abstract class HiddenWindowMixin {
    private static final long SDL_WINDOW_HIDDEN = 0x8L;

    @ModifyConstant(method = "createWindow", constant = @org.spongepowered.asm.mixin.injection.Constant(longValue = 8224L))
    private long mcaddon$hidden(long flags) {
        return flags | SDL_WINDOW_HIDDEN;
    }
}
*///?} else {
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Leaves the test client's window hidden, so a run never takes the desktop's focus. */
@Mixin(Minecraft.class)
public abstract class HiddenWindowMixin {
    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwShowWindow(J)V"))
    private void mcaddon$keepHidden(long window) {
    }
}
//?}
