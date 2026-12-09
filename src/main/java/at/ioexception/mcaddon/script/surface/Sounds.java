package at.ioexception.mcaddon.script.surface;

import at.ioexception.mcaddon.bedrock.behaviour.ServerSoundDefinition;
import at.ioexception.mcaddon.convert.BedrockSoundNames;
import at.ioexception.mcaddon.network.Channels;
import at.ioexception.mcaddon.script.ScriptCoverage;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.Value;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/**
 * The sounds a script plays, changes, stops and looks up.
 *
 * Each play hands back the players it was sent to, which is what a `SoundInstance` keeps so that
 * a change reaches the same clients. A client running this mod is sent the sound under the
 * instance's id, so a change names that one sound; any other client gets Java's own sound packet
 * and hears no change but a stop. The server keeps nothing about a sound once it is sent.
 */
public final class Sounds extends Surface {
    public static final String KIND = "script_sound";

    private final String namespace;
    private final Map<String, ServerSoundDefinition> definitions;

    public Sounds(MinecraftServer server, ScriptCoverage coverage, String namespace,
        Map<String, ServerSoundDefinition> definitions) {
        super(server, coverage);
        this.namespace = namespace;
        this.definitions = definitions;
    }

    /** Every server sound definition the behaviour packs carry, as JSON. */
    @HostAccess.Export
    public String definitions() {
        JsonArray all = new JsonArray();
        definitions.values().forEach(definition -> all.add(definition.forScript()));
        return all.toString();
    }

    @HostAccess.Export
    public String[] playAt(String instance, String id, String sound, double volume, double pitch) {
        Entity entity = entity(id);
        if (entity == null) return new String[0];
        return playAtLocation(instance, dimensionOf(entity.level()), sound, entity.getX(), entity.getY(),
            entity.getZ(), volume, pitch);
    }

    /**
     * A sound only one player hears, played where that player is standing.
     *
     * Sent down that player's own connection rather than through the level, because a level plays a
     * sound to everybody in range of it.
     */
    @HostAccess.Export
    public String[] playTo(String instance, String id, String sound, double volume, double pitch) {
        Holder<SoundEvent> event = event(sound);
        if (event == null || !(entity(id) instanceof ServerPlayer player)) return new String[0];

        send(player, instance, new ClientboundSoundPacket(event, SoundSource.NEUTRAL, player.getX(),
            player.getY(), player.getZ(), (float) volume, (float) pitch, player.getRandom().nextLong()));
        return new String[] {player.getStringUUID()};
    }

    /**
     * A sound everybody near the spot hears.
     *
     * Java's reach is the one its level plays a sound with. A server sound definition stating a
     * `broadcast_range` replaces it with that distance across, as far as the server's view distance.
     */
    @HostAccess.Export
    public String[] playAtLocation(String instance, String dimension, String sound, double x, double y,
        double z, double volume, double pitch) {
        ServerLevel level = level(dimension);
        Holder<SoundEvent> event = event(sound);
        if (level == null || event == null) return new String[0];

        List<ServerPlayer> heard = level.players().stream().filter(reach(sound, event.value(), x, y, z,
            (float) volume)).toList();
        ClientboundSoundPacket packet = new ClientboundSoundPacket(event, SoundSource.NEUTRAL, x, y, z,
            (float) volume, (float) pitch, level.getRandom().nextLong());
        heard.forEach(player -> send(player, instance, packet));
        return heard.stream().map(ServerPlayer::getStringUUID).toArray(String[]::new);
    }

    private Predicate<ServerPlayer> reach(String sound, SoundEvent event, double x, double y, double z,
        float volume) {
        ServerSoundDefinition definition = definitions.get(sound.toLowerCase(Locale.ROOT));
        if (definition == null || definition.broadcastRange() < 0) {
            double range = event.getRange(volume);
            return player -> player.distanceToSqr(x, y, z) < range * range;
        }

        int chunks = server.getPlayerList().getViewDistance();
        return player -> definition.carriesAcross(x, z, player.getX(), player.getZ())
            && Math.abs((int) Math.floor(x) - player.getBlockX()) >> 4 <= chunks
            && Math.abs((int) Math.floor(z) - player.getBlockZ()) >> 4 <= chunks;
    }

    /**
     * Sends a client running this mod the sound under the instance's id, and any other client
     * Java's own packet.
     */
    private static void send(ServerPlayer player, String instance, ClientboundSoundPacket packet) {
        if (!Channels.canInstruct(player)) {
            player.connection.send(packet);
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("id", instance);
        body.addProperty("action", "play");
        body.addProperty("sound", packet.getSound().value().location().toString());
        body.addProperty("x", packet.getX());
        body.addProperty("y", packet.getY());
        body.addProperty("z", packet.getZ());
        body.addProperty("volume", packet.getVolume());
        body.addProperty("pitch", packet.getPitch());
        body.addProperty("seed", packet.getSeed());
        Channels.sendInstruction(player, KIND, body.toString());
    }

    /**
     * Hands one change of one sound to the clients it was sent to that run this mod.
     *
     * `change` is the instruction without its id: an `action` (`pause`, `resume`, `seek`, `pitch`,
     * `volume` or `fade`) and the numbers that action reads.
     */
    @HostAccess.Export
    public void change(String instance, Value players, String change) {
        JsonObject body = Json.parse(change).getAsJsonObject();
        body.addProperty("id", instance);
        String encoded = body.toString();
        players(players).filter(Channels::canInstruct)
            .forEach(player -> Channels.sendInstruction(player, KIND, encoded));
    }

    /**
     * Stops one sound on the clients it was sent to.
     *
     * A client running this mod stops that sound alone. Java's own client stops a sound by its event
     * and its source, so on such a client every copy of that event a script played stops with it.
     */
    @HostAccess.Export
    public void stop(String instance, String sound, Value players) {
        Identifier parsed = BedrockSoundNames.played(sound, namespace);
        if (parsed == null) return;

        ClientboundStopSoundPacket packet = new ClientboundStopSoundPacket(parsed, SoundSource.NEUTRAL);
        JsonObject body = new JsonObject();
        body.addProperty("id", instance);
        body.addProperty("action", "stop");
        String encoded = body.toString();
        players(players).forEach(player -> {
            if (Channels.canInstruct(player)) {
                Channels.sendInstruction(player, KIND, encoded);
            } else {
                player.connection.send(packet);
            }
        });
    }

    private Stream<ServerPlayer> players(Value players) {
        if (players == null || !players.hasArrayElements()) return Stream.empty();
        return LongStream.range(0, players.getArraySize())
            .mapToObj(i -> entity(players.getArrayElement(i).asString()))
            .filter(ServerPlayer.class::isInstance).map(ServerPlayer.class::cast);
    }

    private Holder<SoundEvent> event(String sound) {
        Identifier parsed = BedrockSoundNames.played(sound, namespace);
        if (parsed == null) return null;

        return BuiltInRegistries.SOUND_EVENT.getOptional(parsed).map(BuiltInRegistries.SOUND_EVENT::wrapAsHolder)
            .orElseGet(() -> {
                coverage.missingSound(parsed.toString());
                return null;
            });
    }
}
