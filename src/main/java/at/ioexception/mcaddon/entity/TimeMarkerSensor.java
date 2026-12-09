package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.server.level.ServerLevel;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * `minecraft:time_marker_sensor`: raises an event on the entity when a time marker of a world clock
 * fires.
 *
 * A clock and a marker are named as Java names them, a bare name being in `minecraft:`, so
 * `minecraft:overworld` and `minecraft:noon` are the overworld's clock and Java's noon. A marker
 * fires when the clock's count of the times it has passed the marker goes up, whether the clock
 * ticked past it or was set forward over it, once however many it passed. A clock set back fires
 * nothing. The count is first taken when the entity starts carrying the trigger, so a marker passed
 * while the entity was not loaded fires nothing. A clock or a marker the world does not have never
 * fires and is named among the pack's answers. Before 26 Java has no world clocks and nothing fires.
 */
final class TimeMarkerSensor {
    private final Map<JsonObject, Long> counted = new HashMap<>();
    private final Set<JsonObject> unknown = new HashSet<>();

    /** Fires each trigger whose marker the clock has passed since the last tick. */
    public void tick(AddonEntity owner, ServerLevel level) {
        JsonObject sensor = owner.components().live("minecraft:time_marker_sensor");
        if (sensor == null) {
            counted.clear();
            return;
        }

        // A JSON object equals another with the same fields, so an entry repeating an earlier one
        // is the same key and counts once.
        Set<JsonObject> triggers = new LinkedHashSet<>();
        Json.list(sensor, "triggers").stream().filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject).forEach(triggers::add);
        counted.keySet().retainAll(triggers);
        for (JsonObject trigger : triggers) {
            Long count = count(trigger, level);
            if (count == null) {
                if (unknown.add(trigger)) {
                    GapReport.current().undeclared("time marker " + Json.text(trigger, "time_marker", null)
                        + " on clock " + Json.text(trigger, "clock", null));
                }
                continue;
            }
            Long before = counted.put(trigger, count);
            String event = Goals.event(trigger, "on_time_marker");
            if (before != null && count > before && event != null) {
                EntityEvents.trigger(owner, event, null, ServerHooks.state());
            }
        }
    }

    /** How many times the clock has passed the marker, or null where the world has no such marker. */
    private static Long count(JsonObject trigger, ServerLevel level) {
        //? if >=26 {
        String clockName = Json.text(trigger, "clock", null);
        String markerName = Json.text(trigger, "time_marker", null);
        net.minecraft.resources.Identifier clock =
            clockName == null ? null : net.minecraft.resources.Identifier.tryParse(clockName);
        net.minecraft.resources.Identifier marker =
            markerName == null ? null : net.minecraft.resources.Identifier.tryParse(markerName);
        if (clock == null || marker == null) return null;

        AtomicReference<net.minecraft.world.clock.ClockTimeMarker> found = new AtomicReference<>();
        level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.TIMELINE).listElements()
            .forEach(timeline -> timeline.value().registerTimeMarkers((key, timeMarker) -> {
                if (key.identifier().equals(marker) && timeMarker.clock().is(clock)) found.set(timeMarker);
            }));
        net.minecraft.world.clock.ClockTimeMarker named = found.get();
        return named == null ? null
            : named.getRepetitionCount(
                at.ioexception.mcaddon.platform.Platform.clockTicks(level.clockManager(), named.clock()));
        //?} else {
        /*return null;
        *///?}
    }
}
