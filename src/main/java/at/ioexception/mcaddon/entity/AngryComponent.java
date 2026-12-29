package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockUnits;
import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.util.RandomSource;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * `minecraft:angry`: how long the anger lasts, the sound it makes, who it spares and how far it
 * spreads. Mojang's older files spell `broadcast_anger` and `broadcast_range` in camel case, which
 * is read where the snake case is missing.
 *
 * @param duration          seconds of anger
 * @param durationDelta     seconds either way the calm is spread by, so a crowd does not settle at once
 * @param soundIntervalLow  the shortest wait between angry sounds, in seconds
 * @param soundIntervalHigh the longest wait between angry sounds, in seconds
 * @param broadcastTargets  the families told of the quarry; empty tells the entity's own type
 * @param spared            `filters`, naming who the entity leaves alone while angry, or null where
 *                          it states none
 */
public record AngryComponent(double duration, double durationDelta, @Nullable String angrySound,
                             double soundIntervalLow, double soundIntervalHigh, @Nullable String calmEvent,
                             boolean broadcastAnger, boolean broadcastAngerOnAttack,
                             boolean broadcastAngerOnBeingAttacked, boolean broadcastAngerWhenDying,
                             double broadcastRange, Set<String> broadcastTargets, Filter broadcastFilters,
                             @Nullable Filter spared) {

    /** Null where the entity carries no `minecraft:angry` now. */
    public static @Nullable AngryComponent tryFrom(EntityComponents live) {
        return live.typed(AngryComponent.class, components -> tryFrom(components.live("minecraft:angry")));
    }

    /** Null for no body, which is a group or a definition stating no anger. */
    public static @Nullable AngryComponent tryFrom(@Nullable JsonObject body) {
        if (body == null) return null;

        JsonObject interval = body.has("sound_interval") && body.get("sound_interval").isJsonObject()
            ? body.getAsJsonObject("sound_interval") : null;
        double low = Json.number(interval, "range_min", 0);
        return new AngryComponent(Json.number(body, "duration", 25), Json.number(body, "duration_delta", 0),
            Json.text(body, "angry_sound", null), low, Math.max(low, Json.number(interval, "range_max", 0)),
            Goals.event(body, "calm_event"),
            Json.flag(body, "broadcast_anger", Json.flag(body, "broadcastAnger", false)),
            Json.flag(body, "broadcast_anger_on_attack", false),
            Json.flag(body, "broadcast_anger_on_being_attacked", false),
            Json.flag(body, "broadcast_anger_when_dying", true),
            Json.number(body, "broadcast_range", Json.number(body, "broadcastRange", 20)),
            Json.list(body, "broadcast_targets").stream()
                .filter(JsonElement::isJsonPrimitive)
                .map(JsonElement::getAsString)
                .collect(Collectors.toUnmodifiableSet()),
            Goals.filter(body, "broadcast_filters"),
            body.has("filters") ? Goals.filter(body, "filters") : null);
    }

    /** Ticks until the next angry sound, drawn evenly from the sound interval. */
    int soundWait(RandomSource random) {
        return (int) ((soundIntervalLow + random.nextDouble() * (soundIntervalHigh - soundIntervalLow))
            * BedrockUnits.TICKS_PER_SECOND);
    }

    /** Ticks until the anger ends, the duration spread by up to `duration_delta` either way. */
    int calmWait() {
        return BedrockUnits.ticks(duration
            + (durationDelta > 0 ? ThreadLocalRandom.current().nextDouble(-durationDelta, durationDelta) : 0));
    }
}
