package at.ioexception.mcaddon.client.render;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

import java.nio.FloatBuffer;

/**
 * Some of the {@link StateSlot}s of {@link VibrantState#STATE}, written each client tick by the code
 * that owns what they hold. A slot no row writes this tick holds nothing.
 */
@FunctionalInterface
interface StateRows {
    void write(FloatBuffer state, Tick tick);

    /** What a row reads from. The level and the camera are null while no world is open. */
    record Tick(Minecraft client, ClientLevel level, Camera camera) {
        float partialTick() {
            return client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        }
    }
}
