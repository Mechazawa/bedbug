package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.PlayerSounds;
import at.ioexception.mcaddon.mixin.ChannelAccessor;
import at.ioexception.mcaddon.mixin.SoundEngineAccessor;
import at.ioexception.mcaddon.mixin.SoundManagerAccessor;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.ToDoubleFunction;

/**
 * A script's controls of one sound, read back off the OpenAL source the client plays it on.
 *
 * The test pack's `tp:hum` is a four second tone at a volume of 0.8, which the script plays to the
 * player and then turns down, slows below Java's lowest pitch, pauses, resumes, moves to its second
 * second, fades out and stops, each through `/scriptevent tp:sound_hum`.
 */
public final class SoundInstanceClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 60;
    private static final int SETTLE = 5;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            hum(world, "play");
            String id = world.getServer().computeOnServer(server -> Platform.tagsOf(server.getPlayerList()
                .getPlayers().getFirst()).stream().filter(tag -> tag.startsWith("tp:hum_")).findFirst()
                .map(tag -> tag.substring("tp:hum_".length())).orElse(""));
            Worlds.waitForClient(context, client -> PlayerSounds.playing(id) != null, PATIENCE,
                () -> "The client never played the hum " + id + ".");
            waitForState(context, id, AL10.AL_PLAYING);
            float full = read(context, id, AL10.AL_GAIN);

            hum(world, "volume 0.5");
            context.waitTicks(SETTLE);
            Assert.near(read(context, id, AL10.AL_GAIN), full / 2, 0.001, "the gain at half the volume");

            hum(world, "pitch 0.25");
            context.waitTicks(SETTLE);
            Assert.near(read(context, id, AL10.AL_PITCH), 0.25, 0.001, "the pitch below Java's lowest");

            hum(world, "pause");
            waitForState(context, id, AL10.AL_PAUSED);
            float paused = read(context, id, AL11.AL_SEC_OFFSET);
            context.waitTicks(10);
            Assert.near(read(context, id, AL11.AL_SEC_OFFSET), paused, 0.0001, "the offset of a paused hum");

            hum(world, "resume");
            waitForState(context, id, AL10.AL_PLAYING);

            hum(world, "seek 2");
            context.waitTicks(SETTLE);
            float offset = read(context, id, AL11.AL_SEC_OFFSET);
            Assert.that(offset >= 2 && offset < 2.3, "the hum was moved to " + offset + " rather than 2 seconds.");

            hum(world, "fade 2 0");
            Worlds.waitForClient(context, client -> gain(id) < full / 2 * 0.9, PATIENCE,
                () -> "The hum never faded.");
            float fading = read(context, id, AL10.AL_GAIN);
            Assert.that(fading > 0, "The hum went silent at once rather than over two seconds.");
            Worlds.waitForClient(context, client -> gain(id) == 0, PATIENCE,
                () -> "The hum never faded out.");

            hum(world, "stop");
            Worlds.waitForClient(context, client -> PlayerSounds.playing(id) == null, PATIENCE,
                () -> "The hum was never stopped.");
        }
    }

    private static void hum(TestSingleplayerContext world, String command) {
        world.getServer().runCommand("bedrock execute as @a run scriptevent tp:sound_hum " + command);
    }

    private static void waitForState(ClientGameTestContext context, String id, int state) {
        Worlds.waitForClient(context, client -> state(id) == state, PATIENCE,
            () -> "The hum's source never reached state " + state + ".");
    }

    private static float gain(String id) {
        return query(id, source -> AL10.alGetSourcef(source, AL10.AL_GAIN)).join();
    }

    private static int state(String id) {
        return Math.round(query(id, source -> AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE)).join());
    }

    private static float read(ClientGameTestContext context, String id, int parameter) {
        return context.computeOnClient(client -> query(id, source -> AL10.alGetSourcef(source, parameter)))
            .join();
    }

    /** One number read off the source the hum plays on, on the sound thread. */
    private static CompletableFuture<Float> query(String id, ToDoubleFunction<Integer> read) {
        CompletableFuture<Float> answer = new CompletableFuture<>();
        PlayerSounds.ScriptSound sound = PlayerSounds.playing(id);
        SoundEngine engine = ((SoundManagerAccessor) Minecraft.getInstance()
            .getSoundManager()).mcaddon$engine();
        ChannelAccess.ChannelHandle handle = sound == null ? null
            : ((SoundEngineAccessor) engine).mcaddon$channels().get(sound);
        if (handle == null) return CompletableFuture.completedFuture(Float.NaN);

        handle.execute(channel -> answer.complete(
            (float) read.applyAsDouble(((ChannelAccessor) channel).mcaddon$source())));
        return answer.completeOnTimeout(Float.NaN, 1, TimeUnit.SECONDS);
    }
}
