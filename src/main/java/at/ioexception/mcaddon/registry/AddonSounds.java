package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.EntitySounds;
import at.ioexception.mcaddon.bedrock.EventSounds;
import at.ioexception.mcaddon.bedrock.MusicDefinitions;
import at.ioexception.mcaddon.convert.BedrockSoundNames;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.convert.Names;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.core.Holder;
import net.minecraft.sounds.Music;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One sound event per definition a pack ships.
 *
 * Registered from the common initialiser rather than the client one: the server needs the ids to
 * exist before it can tell a client to play one.
 */
public final class AddonSounds {
    /** The track a pack asked for in each biome, by the name Bedrock and Java both give the biome. */
    private static final Map<String, Music> MUSIC = new LinkedHashMap<>();

    /** What each level sound event the active packs give a sound plays. */
    private static final Map<String, EventSound> EVENTS = new LinkedHashMap<>();

    /** How far, in blocks, a sound whose `min_distance` reaches its greatest distance fades over. */
    private static final float LAST_FADE = 1 / 16f;

    /** The `min_distance` of each active pack sound event that states one, by its id. */
    private static volatile Map<String, Float> fullVolumeWithin = Map.of();

    /** What the active packs' `sounds.json` says each entity makes, by the name it is keyed under. */
    private static volatile Map<String, Voice> voices = Map.of();

    /**
     * The moment Bedrock files each of Java's own mob sounds under, by the last part of the Java id:
     * `entity.villager.trade` is the villager's `haggle`.
     */
    private static final Map<String, String> MOMENTS = Map.of("ambient", "ambient", "hurt", "hurt",
        "death", "death", "step", "step", "trade", "haggle", "yes", "haggle.yes", "no", "haggle.no");

    private AddonSounds() {
    }

    /** What plays, how loud and at what pitch. */
    public record Played(SoundEvent sound, float volume, float pitch) {
    }

    /** One pack's entry for an entity, with the names it gives read against that pack's own sounds. */
    private record Voice(EntitySounds sounds, String namespace, List<String> defined) {
        /**
         * What plays in place of `sound`, the Java sound this entity is about to make: the sound
         * itself where the entry names nothing for that moment, the entry's own sound where it names
         * one Java has, and null where the entry makes no sound for it. The moment's own volume
         * scales `volume` and its own pitch range replaces `pitch`.
         */
        Played replace(Entity entity, SoundEvent sound, float volume, float pitch) {
            Identifier id = BuiltInRegistries.SOUND_EVENT.getKey(sound);
            String path = id == null ? "" : id.getPath();
            String moment = path.startsWith("entity.") ? MOMENTS.get(path.substring(path.lastIndexOf('.') + 1)) : null;
            if (moment == null || sounds.event(moment) == null) return new Played(sound, volume, pitch);
            if (sounds.silences(moment)) return null;

            SoundEvent named = registered(BedrockSoundNames.java(sounds.event(moment), namespace, defined));
            Float ranged = sounds.momentPitch(moment, entity.getRandom().nextDouble());
            return new Played(named == null ? sound : named,
                (float) (volume * sounds.momentVolume(moment)), ranged == null ? pitch : ranged);
        }
    }

    /**
     * What a mob of the game's own makes in place of `sound`, by what an active resource pack's
     * `sounds.json` says that mob makes: the sound itself where no pack names that moment, the pack's
     * sound where one does, and null where the pack silences it. A pack replacing the game's
     * villagers silences their idle, trade and hurt sounds this way.
     */
    public static Played voiceOf(Entity entity, SoundEvent sound, float volume, float pitch) {
        if (voices.isEmpty() || entity instanceof at.ioexception.mcaddon.entity.AddonEntity) {
            return new Played(sound, volume, pitch);
        }

        String identifier = AddonEntities.identifierOf(entity.getType());
        Voice voice = voices.get(identifier);
        if (voice == null) voice = voices.get(identifier.substring(identifier.indexOf(':') + 1));
        return voice == null ? new Played(sound, volume, pitch) : voice.replace(entity, sound, volume, pitch);
    }

    /** Replaces what each entity makes with what these packs say, a later pack overriding an earlier one. */
    public static void readVoices(List<ConvertedPack> packs) {
        Map<String, Voice> read = new LinkedHashMap<>();
        for (ConvertedPack pack : packs) {
            EntitySounds.readChanged(pack.pack()).forEach((name, sounds) ->
                read.put(name, new Voice(sounds, pack.namespace(), pack.soundEvents())));
        }
        voices = Map.copyOf(read);
    }

    /** Replaces the `min_distance` of each sound event with what these packs' definitions state. */
    public static void readRanges(List<ConvertedPack> packs) {
        Map<String, Float> read = new HashMap<>();
        for (ConvertedPack pack : packs) {
            Path file = pack.pack().file("sounds/sound_definitions.json");
            if (!Files.isRegularFile(file)) continue;
            try {
                JsonObject body = Json.parseObject(file);
                JsonObject entries = body.has("sound_definitions") ? body.getAsJsonObject("sound_definitions") : body;
                entries.entrySet().stream()
                    .filter(entry -> entry.getValue().isJsonObject())
                    .forEach(entry -> {
                        double within = Json.number(entry.getValue().getAsJsonObject(), "min_distance", 0);
                        Names.Identifier event = Names.soundEvent(entry.getKey(), pack.namespace());
                        if (within > 0) read.put(event.namespace() + ":" + event.path(), (float) within);
                    });
            } catch (IOException | RuntimeException unreadable) {
                McAddon.LOGGER.warn("Could not read {}: {}", file, unreadable.toString());
            }
        }
        fullVolumeWithin = Map.copyOf(read);
    }

    /**
     * The OpenAL reference distance a sound of `event` falls off from, or null where it falls off
     * from its source as Java's own sounds do.
     *
     * Bedrock plays a sound at full volume within its `min_distance` and fades it to nothing at its
     * greatest distance. Java's linear distance model does the same from the reference distance to
     * `maxDistance`. A `min_distance` at or past that distance is held just inside it, because the
     * model attenuates nothing when the two meet and turns the fade round when the reference is the
     * larger: such a sound plays at full volume as far as it carries, as Bedrock's does.
     */
    public static Float referenceDistance(Identifier event, float maxDistance) {
        Float within = fullVolumeWithin.get(event.toString());
        return within == null ? null : Math.max(0, Math.min(within, maxDistance - LAST_FADE));
    }

    /**
     * A level sound event as Java plays it: the sound event, how loud and the range of its pitch.
     */
    public record EventSound(SoundEvent sound, float volume, float lowPitch, float highPitch) {
        /** Plays it where the player stands, for every player near enough to hear. */
        public void playAt(net.minecraft.world.entity.player.Player player) {
            float pitch = lowPitch + player.getRandom().nextFloat() * (highPitch - lowPitch);
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(), sound,
                player.getSoundSource(), volume, pitch);
        }
    }

    /**
     * What a level sound event plays: the entry an active pack's `individual_event_sounds` gives it,
     * or else the sound Bedrock's own entry for it names. Null where neither has a Java sound.
     */
    public static EventSound eventSound(String event) {
        EventSound own = EVENTS.get(event);
        if (own != null) return own;

        SoundEvent engine = registered(BedrockSoundNames.javaForEvent(event));
        return engine == null ? null : new EventSound(engine, 1, 1, 1);
    }

    /** The sound event registered under a Java id, or null where there is none or no id. */
    private static SoundEvent registered(String java) {
        Identifier id = java == null ? null : Identifier.tryParse(java);
        return id == null ? null : BuiltInRegistries.SOUND_EVENT.getOptional(id).orElse(null);
    }

    /** What a pack wants playing in the named biome, or null where no pack named that biome. */
    public static Music musicIn(String biome) {
        return MUSIC.get(biome);
    }

    /** Registers every sound event these packs define that is not registered yet, and says how many it registered. */
    public static int register(List<ConvertedPack> packs) {
        Set<String> seen = new HashSet<>();
        int registered = 0;

        for (ConvertedPack pack : packs) {
            for (String event : pack.soundEvents()) {
                if (!seen.add(event)) continue;
                Identifier id = Identifier.tryParse(event);
                if (id == null) {
                    McAddon.LOGGER.warn("{} defines a sound named {}, which is not a usable id.",
                        pack.displayName(), event);
                    continue;
                }
                if (BuiltInRegistries.SOUND_EVENT.containsKey(id)) continue;
                Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
                registered++;
            }
        }
        return registered;
    }

    /**
     * Replaces the level sound events these packs give a sound with what these packs say, a later
     * pack overriding an earlier one as Bedrock's pack stack does.
     *
     * Only an item's `minecraft:swing_sounds` asks for a level sound event, so an entry no item
     * names, which in Bedrock would change that moment for every player, is reported instead.
     *
     * @param named the level sound events the active items name
     */
    public static void readEvents(List<ConvertedPack> packs, Set<String> named) {
        EVENTS.clear();
        for (ConvertedPack pack : packs) {
            EventSounds.readAll(pack.pack()).forEach((event, entry) -> {
                if (!named.contains(event)) {
                    pack.pack().gaps().unsupported("sounds.json individual_event_sounds " + event);
                    return;
                }
                SoundEvent sound = registered(
                    BedrockSoundNames.java(entry.sound(), pack.namespace(), pack.soundEvents()));
                if (sound == null) {
                    pack.pack().gaps().unsupported("individual_event_sounds naming " + entry.sound());
                    return;
                }
                EVENTS.put(event, new EventSound(sound, entry.volume(),
                    (float) entry.pitch()[0], (float) entry.pitch()[1]));
            });
        }
        named.stream().filter(event -> eventSound(event) == null)
            .forEach(event -> GapReport.current().unsupported("swing sound " + event));
    }

    /** Replaces the music chosen per biome with what these packs choose. */
    public static void readMusic(List<ConvertedPack> packs) {
        MUSIC.clear();
        packs.forEach(AddonSounds::readMusic);
    }

    /**
     * The music a pack chose per biome, against the sound events it just registered.
     *
     * A definition naming one of Bedrock's own tracks has no definition in the pack to convert, so
     * it is read as Java's equivalent. One neither the pack nor the engine has plays nothing, so it
     * is left out and the biome keeps whatever the game already plays there.
     */
    private static void readMusic(ConvertedPack pack) {
        MusicDefinitions.readAll(pack.pack()).forEach((biome, music) -> {
            SoundEvent event = registered(BedrockSoundNames.java(music.event(), pack.namespace(),
                pack.soundEvents()));
            if (event == null) {
                pack.pack().gaps().unsupported("music_definitions naming " + music.event());
                return;
            }
            MUSIC.put(biome, new Music(Holder.direct(event),
                music.minDelay(), music.maxDelay(), false));
        });
    }
}
