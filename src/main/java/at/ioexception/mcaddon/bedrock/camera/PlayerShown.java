package at.ioexception.mcaddon.bedrock.camera;

import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * What of the player a camera draws.
 *
 * `effects` is a preset's `player_effects`: whether the world is drawn through the player's mob
 * effects, such as night vision and blindness. Mojang's camera command introduction says
 * `minecraft:free` and every preset built on it draw without them unless the preset asks, so they
 * start off for those and on for the cameras tied to the player.
 *
 * `extended` is `extend_player_rendering`: whether the player, what it rides and what it leads are
 * drawn however far the camera stands from them. Mojang's protocol carries no such field to the
 * client and its introduction calls the extension one that needs no action, so it starts on and a
 * preset may turn it off.
 */
public record PlayerShown(boolean effects, boolean extended) {
    public static final PlayerShown DEFAULT = new PlayerShown(true, true);

    /** What a built-in camera draws before any preset says more. */
    static PlayerShown of(CameraView.Preset camera) {
        return new PlayerShown(camera != CameraView.Preset.FREE, true);
    }

    PlayerShown inheritedBy(JsonObject body) {
        return new PlayerShown(Json.bool(body, "player_effects", effects),
            Json.bool(body, "extend_player_rendering", extended));
    }

    JsonObject json() {
        JsonObject json = new JsonObject();
        json.addProperty("player_effects", effects);
        json.addProperty("extend_player_rendering", extended);
        return json;
    }

    static PlayerShown read(JsonElement written) {
        return written == null || !written.isJsonObject() ? DEFAULT : DEFAULT.inheritedBy(written.getAsJsonObject());
    }
}
