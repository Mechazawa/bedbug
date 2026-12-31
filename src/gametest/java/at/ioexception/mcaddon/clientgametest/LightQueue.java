package at.ioexception.mcaddon.clientgametest;

/** Whether the client level works through its queue of light updates from the server (`LightQueueMixin`). */
public final class LightQueue {
    public static volatile boolean held;

    private LightQueue() {
    }
}
