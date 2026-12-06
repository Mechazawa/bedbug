package at.ioexception.mcaddon.script.surface;

import at.ioexception.mcaddon.bedrock.behaviour.ServerSoundDefinition;
import at.ioexception.mcaddon.convert.BedrockSoundNames;
import at.ioexception.mcaddon.script.ScriptCoverage;
import com.google.gson.JsonArray;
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

/**
 * The sounds a script plays, stops and looks up.
 *
 * Each play hands back the players it was sent to, which is what a `SoundInstance` keeps so that
 * stopping it reaches the same clients. The server keeps nothing about a sound once it is sent.
 */
public final class Sounds extends Surface {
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
    public String[] playAt(String id, String sound, double volume, double pitch) {
        Entity entity = entity(id);
        if (entity == null) return new String[0];
        return playAtLocation(dimensionOf(entity.level()), sound, entity.getX(), entity.getY(), entity.getZ(),
            volume, pitch);
    }

    /**
     * A sound only one player hears, played where that player is standing.
     *
     * Sent down that player's own connection rather than through the level, because a level plays a
     * sound to everybody in range of it.
     */
    @HostAccess.Export
    public String[] playTo(String id, String sound, double volume, double pitch) {
        Holder<SoundEvent> event = event(sound);
        if (event == null || !(entity(id) instanceof ServerPlayer player)) return new String[0];

        player.connection.send(new ClientboundSoundPacket(event, SoundSource.NEUTRAL, player.getX(),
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
    public String[] playAtLocation(String dimension, String sound, double x, double y, double z,
        double volume, double pitch) {
        ServerLevel level = level(dimension);
        Holder<SoundEvent> event = event(sound);
        if (level == null || event == null) return new String[0];

        List<ServerPlayer> heard = level.players().stream().filter(reach(sound, event.value(), x, y, z,
            (float) volume)).toList();
        ClientboundSoundPacket packet = new ClientboundSoundPacket(event, SoundSource.NEUTRAL, x, y, z,
            (float) volume, (float) pitch, level.getRandom().nextLong());
        heard.forEach(player -> player.connection.send(packet));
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
     * Stops one sound on the clients it was sent to.
     *
     * Java's client stops a sound by its event and its source, so every copy of that event a script
     * played on those clients stops with it.
     */
    @HostAccess.Export
    public void stop(String sound, Value players) {
        Identifier parsed = BedrockSoundNames.played(sound, namespace);
        if (parsed == null || players == null || !players.hasArrayElements()) return;

        ClientboundStopSoundPacket packet = new ClientboundStopSoundPacket(parsed, SoundSource.NEUTRAL);
        for (long i = 0; i < players.getArraySize(); i++) {
            if (entity(players.getArrayElement(i).asString()) instanceof ServerPlayer player) {
                player.connection.send(packet);
            }
        }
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
