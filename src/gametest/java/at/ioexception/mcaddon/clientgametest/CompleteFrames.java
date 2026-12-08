package at.ioexception.mcaddon.clientgametest;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Asks Sodium to draw every frame of a client game test with each pending chunk section built.
 *
 * Sodium builds most sections over later frames, and its answer to Fabric's `waitForChunksRender`
 * counts only the builds waiting in its queue, so a frame could lack blocks the client had been
 * sent. This is the FREX flawless frames entrypoint Sodium reads as the client starts.
 */
public final class CompleteFrames implements Consumer<Function<String, Consumer<Boolean>>> {
    @Override
    public void accept(Function<String, Consumer<Boolean>> provider) {
        provider.apply("mcaddon client game tests").accept(true);
    }
}
