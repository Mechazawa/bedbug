package at.ioexception.mcaddon.clientgametest.mixin;

import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Sets how long the player has seen under water, which decides how far Java's water fog reaches. */
@Mixin(LocalPlayer.class)
public interface LocalPlayerAccessor {
    @Accessor("waterVisionTime")
    void mcaddon$setWaterVisionTime(int ticks);
}
