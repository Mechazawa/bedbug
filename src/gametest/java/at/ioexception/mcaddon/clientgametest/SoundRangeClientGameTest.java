package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.clientgametest.mixin.SoundEngineAccessor;
import at.ioexception.mcaddon.clientgametest.mixin.SoundManagerAccessor;
import at.ioexception.mcaddon.mixin.ChannelAccessor;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import org.lwjgl.openal.AL10;

import java.util.concurrent.CompletableFuture;

/**
 * A pack sound's `min_distance` read back off the OpenAL source it plays on.
 *
 * `tp:sprite.chime` states a `min_distance` of 4 and a `max_distance` of 24, so its source falls off
 * linearly from 4 blocks to 24. `tp:sentinel.charge` states neither, so its source falls off from
 * where it stands, as Java's own sounds do.
 */
public final class SoundRangeClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 40;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);

            float[] chime = distances(context, "tp:sprite.chime");
            Assert.that(chime[0] == 4 && chime[1] == 24,
                "tp:sprite.chime falls off from 4 blocks to 24, and its source was given a reference distance of "
                    + chime[0] + " and a greatest distance of " + chime[1] + ".");

            float[] charge = distances(context, "tp:sentinel.charge");
            Assert.that(charge[0] == 0,
                "tp:sentinel.charge states no min_distance, and its source was given a reference distance of "
                    + charge[0] + ".");
        }
    }

    /** The reference distance and the greatest distance of the source `event` plays on. */
    private static float[] distances(ClientGameTestContext context, String event) {
        CompletableFuture<float[]> read = new CompletableFuture<>();
        context.runOnClient(client -> {
            SoundInstance sound = new SimpleSoundInstance(Identifier.parse(event), SoundSource.NEUTRAL, 1, 1,
                RandomSource.create(), false, 0, SoundInstance.Attenuation.LINEAR, 0.5, 100, 0.5, false);
            SoundEngine.PlayResult played = client.getSoundManager().play(sound);
            Assert.that(played != SoundEngine.PlayResult.NOT_STARTED, event + " did not start playing.");
            SoundEngine engine = ((SoundManagerAccessor) client.getSoundManager()).mcaddon$engine();
            ChannelAccess.ChannelHandle handle = ((SoundEngineAccessor) engine).mcaddon$channels().get(sound);
            handle.execute(channel -> {
                int source = ((ChannelAccessor) channel).mcaddon$source();
                read.complete(new float[] {AL10.alGetSourcef(source, AL10.AL_REFERENCE_DISTANCE),
                    AL10.alGetSourcef(source, AL10.AL_MAX_DISTANCE)});
            });
        });
        Worlds.waitForClient(context, client -> read.isDone(), PATIENCE,
            () -> "The source " + event + " plays on was never read.");
        return read.join();
    }
}
