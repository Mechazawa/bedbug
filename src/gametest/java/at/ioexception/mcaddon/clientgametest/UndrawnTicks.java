package at.ioexception.mcaddon.clientgametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Client ticks run with no frame drawn between them, for a wait whose outcome is counted in ticks
 * alone. A frame on Mesa's software renderer takes far longer than a tick.
 */
public final class UndrawnTicks {
    /** Read by `UndrawnTicksMixin`, which leaves `Minecraft.renderFrame` out while it is true. */
    public static volatile boolean undrawn;

    private UndrawnTicks() {
    }

    static void waitTicks(ClientGameTestContext context, int ticks) {
        undrawn = true;
        try {
            context.waitTicks(ticks);
        } finally {
            undrawn = false;
        }
    }
}
