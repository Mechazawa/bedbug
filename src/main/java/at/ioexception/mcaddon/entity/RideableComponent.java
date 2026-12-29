package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockUnits;
import at.ioexception.mcaddon.bedrock.behaviour.Families;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/**
 * `minecraft:rideable` as the live set states it: how many ride, who may, where each sits and what
 * getting on and off raises.
 *
 * @param passengerMaxWidth the widest rider allowed on, or nothing for any width
 * @param familyTypes       the families that may ride; empty allows anyone
 * @param dismountsOnTop    `dismount_mode` `on_top_center`, which puts a rider getting off on top of
 *                          the entity's box rather than beside it
 */
public record RideableComponent(int seatCount, double passengerMaxWidth, List<String> familyTypes,
                                @Nullable String onRiderEnter, @Nullable String onRiderExit,
                                boolean dismountsOnTop, boolean pullsInEntities,
                                boolean crouchingSkipsInteract, List<Seat> seats) {

    /**
     * One seat. A seat is in use while the number of riders lies between its `min_rider_count` and
     * its `max_rider_count`, and states no `max_rider_count` to take any number.
     *
     * @param rotateRiderBy     the Molang the pack wrote, kept as its own element so a parsed
     *                          expression can be cached by it
     * @param lockRiderRotation how many degrees the rider may turn from its seat's facing, or null
     *                          where the seat states no number
     */
    public record Seat(double minRiders, double maxRiders, @Nullable JsonElement position,
                       @Nullable JsonElement rotateRiderBy, @Nullable Float lockRiderRotation) {

        boolean inUse(int riders) {
            return minRiders <= riders && riders <= maxRiders;
        }

        /** Where the seat puts a rider in blocks along the entity's own axes, Java's way up. */
        Vec3 offset() {
            return BedrockUnits.blocks(position, Vec3.ZERO);
        }
    }

    /** Null where the entity carries no `minecraft:rideable` now. */
    public static @Nullable RideableComponent tryFrom(EntityComponents live) {
        return live.typed(RideableComponent.class, components -> tryFrom(components.live("minecraft:rideable")));
    }

    /** Null for no body, which is a group or a definition stating no rideable. */
    public static @Nullable RideableComponent tryFrom(@Nullable JsonObject body) {
        if (body == null) return null;

        List<Seat> seats = Json.list(body, "seats").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .map(seat -> {
                JsonElement lock = seat.get("lock_rider_rotation");
                boolean locks = lock != null && lock.isJsonPrimitive() && lock.getAsJsonPrimitive().isNumber();
                return new Seat(Json.number(seat, "min_rider_count", 0),
                    Json.number(seat, "max_rider_count", Integer.MAX_VALUE), seat.get("position"),
                    seat.get("rotate_rider_by"), locks ? (float) Json.number(lock, 0) : null);
            })
            .toList();
        List<String> families = Json.list(body, "family_types").stream()
            .filter(JsonElement::isJsonPrimitive)
            .map(JsonElement::getAsString)
            .toList();
        return new RideableComponent((int) Json.number(body, "seat_count", 1),
            Json.number(body, "passenger_max_width", 0), families,
            Goals.event(body, "on_rider_enter_event"), Goals.event(body, "on_rider_exit_event"),
            "on_top_center".equals(Json.text(body, "dismount_mode", null)),
            Json.flag(body, "pull_in_entities", false), Json.flag(body, "crouching_skip_interact", true), seats);
    }

    /** Whether the passenger is narrow enough and of a family the pack lets ride. */
    boolean carries(Entity passenger) {
        if (passengerMaxWidth > 0 && passenger.getBbWidth() > passengerMaxWidth) return false;
        if (familyTypes.isEmpty()) return true;

        Set<String> carried = Families.of(passenger);
        return familyTypes.stream()
            .anyMatch(family -> carried.contains(family) || (family.equals("player") && passenger instanceof Player));
    }

    /** The seats in use with this many riders aboard, in the order the riders take them. */
    List<Seat> inUse(int riders) {
        return seats.stream().filter(seat -> seat.inUse(riders)).toList();
    }
}
