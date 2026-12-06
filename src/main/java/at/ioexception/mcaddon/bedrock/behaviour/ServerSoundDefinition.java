package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackRole;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What a behaviour pack's `sounds/sound_definitions.json` says about a sound a script plays.
 *
 * The file shares its name with the resource pack's index and nothing else: it registers no audio,
 * and holds the length the server counts a played sound down from, the music it describes, the tags
 * a script filters on and how far a broadcast sound carries.
 *
 * @param seconds the declared length, or a negative number when the definition states none
 * @param realTime whether the length runs on the wall clock rather than on game ticks
 * @param broadcastRange how far across a broadcast sound carries, or a negative number for Java's own reach
 */
public record ServerSoundDefinition(String soundEventId, double seconds, boolean realTime, JsonObject music,
    Map<String, List<String>> tags, double broadcastRange) {

    private static final String FILE = "sounds/sound_definitions.json";

    /** Every definition the behaviour packs carry, by its sound event name in lower case. */
    public static Map<String, ServerSoundDefinition> readAll(List<BedrockPack> packs) {
        Map<String, ServerSoundDefinition> definitions = new LinkedHashMap<>();
        packs.stream().filter(pack -> pack.role() == PackRole.BEHAVIOUR).map(pack -> pack.file(FILE))
            .filter(Files::isRegularFile)
            .forEach(file -> read(file).forEach(definition -> definitions.put(
                definition.soundEventId.toLowerCase(Locale.ROOT), definition)));
        return definitions;
    }

    private static List<ServerSoundDefinition> read(Path file) {
        try {
            return Json.list(Json.parseObject(file), "minecraft:server_sound_definitions").stream()
                .filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject)
                .map(ServerSoundDefinition::tryFrom).filter(java.util.Objects::nonNull).toList();
        } catch (IOException | RuntimeException error) {
            McAddon.LOGGER.warn("Could not read {}: {}", file, error.toString());
            return List.of();
        }
    }

    private static ServerSoundDefinition tryFrom(JsonObject body) {
        String name = Json.text(body, "sound_event_name", null);
        if (name == null || name.isBlank()) return null;

        JsonObject duration = body.has("duration_info") && body.get("duration_info").isJsonObject()
            ? body.getAsJsonObject("duration_info") : new JsonObject();
        JsonObject music = body.has("music_info") && body.get("music_info").isJsonObject()
            ? body.getAsJsonObject("music_info") : null;

        Map<String, List<String>> tags = new LinkedHashMap<>();
        if (body.has("tags") && body.get("tags").isJsonObject()) {
            body.getAsJsonObject("tags").entrySet().forEach(tag -> tags.put(tag.getKey(),
                Json.list(body.getAsJsonObject("tags"), tag.getKey()).stream()
                    .filter(JsonElement::isJsonPrimitive).map(JsonElement::getAsString).toList()));
        }

        return new ServerSoundDefinition(name, Json.number(duration, "seconds", -1),
            "real_time".equals(Json.text(duration, "mode", "game_time")), music,
            body.has("tags") ? tags : null, Json.number(body, "broadcast_range", -1));
    }

    /** What a script's `SoundDefinition` is built from. */
    public JsonObject forScript() {
        JsonObject json = new JsonObject();
        json.addProperty("soundEventId", soundEventId);
        if (seconds >= 0) {
            json.addProperty("seconds", seconds);
            json.addProperty("realTime", realTime);
        }
        if (music != null) json.add("music", music);
        if (tags != null) {
            JsonObject written = new JsonObject();
            tags.forEach((key, values) -> {
                JsonArray list = new JsonArray();
                values.forEach(list::add);
                written.add(key, list);
            });
            json.add("tags", written);
        }
        return json;
    }

    /** Whether a broadcast sound played at the spot reaches a listener standing at the other. */
    public boolean carriesAcross(double fromX, double fromZ, double toX, double toZ) {
        double dx = toX - fromX;
        double dz = toZ - fromZ;
        return dx * dx + dz * dz <= broadcastRange * broadcastRange;
    }
}
