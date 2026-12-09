package at.ioexception.mcaddon.client;

import at.ioexception.mcaddon.mixin.ChannelAccessor;
import at.ioexception.mcaddon.mixin.SoundEngineAccessor;
import at.ioexception.mcaddon.mixin.SoundManagerAccessor;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The sounds a pack's script played on this client, by the id of the script's `SoundInstance`.
 *
 * Java's own sound packet names no instance, so a script's sound arrives as an instruction carrying
 * that id, and every later change to the instance names it again.
 */
public final class PlayerSounds {
    private static final float TICKS_PER_SECOND = 20f;
    private static final Map<String, ScriptSound> PLAYING = new HashMap<>();

    private PlayerSounds() {
    }

    /** One instruction about one of the script's sounds. */
    public static void accept(String body) {
        JsonObject instruction = Json.parse(body).getAsJsonObject();
        String id = Json.text(instruction, "id", "");
        if ("play".equals(Json.text(instruction, "action", ""))) {
            play(id, instruction);
            return;
        }

        ScriptSound sound = PLAYING.get(id);
        if (sound != null) sound.accept(instruction);
    }

    /** The sound a script's instance plays here, for a test to read its source. */
    public static ScriptSound playing(String id) {
        return PLAYING.get(id);
    }

    /** Forgets the sounds that have finished, which the engine no longer holds a channel for. */
    public static void tick() {
        PLAYING.values().removeIf(sound -> !Minecraft.getInstance().getSoundManager().isActive(sound));
    }

    public static void clear() {
        PLAYING.clear();
    }

    private static void play(String id, JsonObject instruction) {
        Identifier event = Identifier.tryParse(Json.text(instruction, "sound", ""));
        if (event == null) return;

        ScriptSound sound = new ScriptSound(SoundEvent.createVariableRangeEvent(event),
            RandomSource.create(instruction.get("seed").getAsLong()), instruction);
        if (Minecraft.getInstance().getSoundManager().play(sound) != SoundEngine.PlayResult.NOT_STARTED) {
            PLAYING.put(id, sound);
        }
    }

    /**
     * One sound a script played, which keeps the volume and pitch multipliers the script set.
     *
     * The engine reads its volume and pitch again every tick, and the variant's own volume and pitch
     * are drawn once, as the variant is picked.
     */
    public static final class ScriptSound extends AbstractTickableSoundInstance {
        private Float variantVolume;
        private Float variantPitch;
        private float fadeFrom;
        private float fadeTo;
        private int fadeTicks;
        private int fadeAge = -1;
        private boolean paused;
        private final AtomicReference<Float> seek = new AtomicReference<>();

        private ScriptSound(SoundEvent event, RandomSource random, JsonObject instruction) {
            super(event, SoundSource.NEUTRAL, random);
            this.x = instruction.get("x").getAsDouble();
            this.y = instruction.get("y").getAsDouble();
            this.z = instruction.get("z").getAsDouble();
            this.volume = instruction.get("volume").getAsFloat();
            this.pitch = instruction.get("pitch").getAsFloat();
        }

        @Override
        public float getVolume() {
            if (sound == null) return volume;
            if (variantVolume == null) variantVolume = sound.getVolume().sample(random);
            return volume * variantVolume;
        }

        @Override
        public float getPitch() {
            if (sound == null) return pitch;
            if (variantPitch == null) variantPitch = sound.getPitch().sample(random);
            return pitch * variantPitch;
        }

        /** A script fades a sound in from nothing, so it may start silent. */
        @Override
        public boolean canStartSilent() {
            return true;
        }

        private void accept(JsonObject instruction) {
            switch (Json.text(instruction, "action", "")) {
                case "stop" -> Minecraft.getInstance().getSoundManager().stop(this);
                case "pause" -> paused = true;
                case "resume" -> paused = false;
                case "seek" -> seek.set(instruction.get("seconds").getAsFloat());
                case "pitch" -> pitch = instruction.get("pitch").getAsFloat();
                case "volume" -> {
                    fadeAge = -1;
                    volume = instruction.get("volume").getAsFloat();
                }
                case "fade" -> {
                    fadeFrom = volume;
                    fadeTo = instruction.get("volume").getAsFloat();
                    fadeTicks = Math.round(instruction.get("duration").getAsFloat() * TICKS_PER_SECOND);
                    fadeAge = 0;
                    fade();
                }
                default -> {
                }
            }
        }

        @Override
        public void tick() {
            if (fadeAge >= 0) {
                fadeAge++;
                fade();
            }

            ChannelAccess.ChannelHandle handle = ((SoundEngineAccessor) ((SoundManagerAccessor) Minecraft
                .getInstance().getSoundManager()).mcaddon$engine()).mcaddon$channels().get(this);
            if (handle == null) return;

            boolean hold = paused;
            boolean streamed = sound != null && sound.shouldStream();
            handle.execute(channel -> {
                if (hold) {
                    channel.pause();
                } else {
                    channel.unpause();
                }
                Float seconds = seek.get();
                if (seconds != null) seekTo(channel, seconds, streamed);
            });
        }

        private void fade() {
            float done = fadeTicks <= 0 ? 1f : Math.min(1f, (float) fadeAge / fadeTicks);
            volume = fadeFrom + (fadeTo - fadeFrom) * done;
            if (done >= 1f) fadeAge = -1;
        }

        /**
         * Moves a static source to the second asked for once its buffer is attached, which happens
         * a moment after it starts. A second past the end of the buffer stops it, as it has played out.
         */
        private void seekTo(com.mojang.blaze3d.audio.Channel channel, float seconds, boolean streamed) {
            if (streamed) {
                seek.compareAndSet(seconds, null);
                return;
            }
            int source = ((ChannelAccessor) channel).mcaddon$source();
            int buffer = AL10.alGetSourcei(source, AL10.AL_BUFFER);
            if (buffer == 0) return;

            seek.compareAndSet(seconds, null);
            int frameBytes = AL10.alGetBufferi(buffer, AL10.AL_CHANNELS) * AL10.alGetBufferi(buffer, AL10.AL_BITS) / 8;
            float length = (float) AL10.alGetBufferi(buffer, AL10.AL_SIZE) / frameBytes
                / AL10.alGetBufferi(buffer, AL10.AL_FREQUENCY);
            if (seconds >= length) {
                channel.stop();
            } else {
                AL10.alSourcef(source, AL11.AL_SEC_OFFSET, seconds);
            }
        }
    }
}
