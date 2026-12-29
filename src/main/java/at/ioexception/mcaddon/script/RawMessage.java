package at.ioexception.mcaddon.script;

import at.ioexception.mcaddon.platform.PlatformCommands;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.Objective;

/**
 * A `RawMessage` or a plain string a script handed over, as the component one player is shown.
 *
 * Built on the server rather than flattened to a string on the script side so a `translate` reaches
 * the client as a translatable component and is read in the language that client is set to. A score
 * naming `*` is the reader's own, which is why a message is built per player.
 */
public record RawMessage(JsonElement raw) {
    public static RawMessage parse(String json) {
        return new RawMessage(json == null ? null : JsonParser.parseString(json));
    }

    public Component to(MinecraftServer server, ServerPlayer viewer) {
        return component(raw, server, viewer);
    }

    private static Component component(JsonElement raw, MinecraftServer server, ServerPlayer viewer) {
        if (raw == null || raw.isJsonNull()) return Component.empty();
        if (raw.isJsonPrimitive()) return Component.literal(raw.getAsString());
        if (raw.isJsonArray()) {
            MutableComponent joined = Component.empty();
            for (JsonElement part : raw.getAsJsonArray()) joined.append(component(part, server, viewer));
            return joined;
        }

        JsonObject message = raw.getAsJsonObject();
        if (message.has("rawtext")) return component(message.get("rawtext"), server, viewer);
        if (message.has("translate")) {
            JsonArray with = argumentList(message.get("with"));
            Object[] arguments = with == null ? new Object[0]
                : with.asList().stream().map(part -> (Object) component(part, server, viewer)).toArray();
            return Component.translatable(message.get("translate").getAsString(), arguments);
        }
        if (message.has("score")) return score(message.getAsJsonObject("score"), server, viewer);
        return Component.literal(message.has("text") ? message.get("text").getAsString() : "");
    }

    /** `with` is either the list itself or an object carrying one under `rawtext`. */
    private static JsonArray argumentList(JsonElement with) {
        if (with == null) return null;
        if (with.isJsonArray()) return with.getAsJsonArray();
        if (!with.isJsonObject()) return null;

        JsonObject wrapper = with.getAsJsonObject();
        return wrapper.has("rawtext") && wrapper.get("rawtext").isJsonArray()
            ? wrapper.getAsJsonArray("rawtext") : null;
    }

    private static Component score(JsonObject score, MinecraftServer server, ServerPlayer viewer) {
        String name = score.has("name") ? score.get("name").getAsString() : null;
        String objective = score.has("objective") ? score.get("objective").getAsString() : null;
        String participant = "*".equals(name) ? viewer.getScoreboardName() : name;

        Objective found = objective == null ? null : server.getScoreboard().getObjective(objective);
        Integer value = found == null || participant == null ? null
            : PlatformCommands.score(server.getScoreboard(), found, participant);
        return Component.literal(value == null ? "" : String.valueOf(value));
    }
}
