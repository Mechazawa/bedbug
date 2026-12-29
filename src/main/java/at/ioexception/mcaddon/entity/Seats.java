package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.animation.AnimationPlayer;
import at.ioexception.mcaddon.bedrock.behaviour.BedrockUnits;
import at.ioexception.mcaddon.bedrock.behaviour.Families;
import at.ioexception.mcaddon.bedrock.entity.EntityQueries;
import at.ioexception.mcaddon.bedrock.molang.MolangEnvironment;
import at.ioexception.mcaddon.bedrock.molang.MolangExpression;
import at.ioexception.mcaddon.bedrock.molang.MolangParser;
import at.ioexception.mcaddon.network.Channels;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerSession;
import at.ioexception.mcaddon.state.AddonState;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The seats `minecraft:rideable` lists on an add-on entity: who may get on, which seat each rider
 * takes, where it puts the rider and how far its `rotate_rider_by` turns the rider from the way the
 * entity faces, and the riders `minecraft:addrider` and `pull_in_entities` put aboard.
 */
public final class Seats {
    private final AddonEntity mount;
    /** Each seat's `rotate_rider_by` as it was parsed, by the element the pack wrote it as. */
    private final Map<JsonElement, MolangExpression> parsed = new IdentityHashMap<>();
    /** How far each rider's seat turns it, by the rider's entity id, on the server and on each client. */
    private final Map<Integer, Float> turns = new HashMap<>();
    private final Map<UUID, AnimationPlayer> questions = new HashMap<>();

    Seats(AddonEntity mount) {
        this.mount = mount;
    }

    /**
     * Where a rider's seat puts it, from the entity's own position, or null where no seat is its.
     *
     * A seat is stated in blocks along the entity's own axes, so it turns with the way the entity
     * faces, and its vertical axis points the way Java's does.
     */
    final Vec3 position(Entity rider) {
        JsonObject seat = of(rider);
        return seat == null ? null : BedrockUnits.blocks(seat.get("position"), Vec3.ZERO)
            .yRot((float) Math.toRadians(-mount.getYRot()));
    }

    /**
     * Who the pack allows on, and how many of them.
     *
     * Bedrock states the seats and the families that may use them, and Java asks the entity each
     * time somebody tries to get on, so both are read back out of the component rather than kept.
     * `minecraft:behavior.player_ride_tamed` is the pack saying a player may only ride once the
     * entity belongs to somebody; its goal only holds the controls it names while a player rides.
     */
    final boolean admits(Entity passenger) {
        EntityComponents components = mount.components();
        if (!components.has("minecraft:rideable")) return false;
        if (passenger instanceof Player && mount.ownerUuid() == null
            && components.has("minecraft:behavior.player_ride_tamed")) {
            return false;
        }
        if (mount.getPassengers().size() >= (int) components.number("minecraft:rideable", "seat_count", 1)) {
            return false;
        }
        double widest = components.number("minecraft:rideable", "passenger_max_width", 0);
        if (widest > 0 && passenger.getBbWidth() > widest) return false;
        return ridableBy(passenger);
    }

    /** A pack listing `family_types` is naming who may ride; listing none allows anyone. */
    private boolean ridableBy(Entity passenger) {
        List<JsonElement> families = mount.components().list("minecraft:rideable", "family_types");
        if (families.isEmpty()) return true;

        Set<String> carried = Families.of(passenger);
        return families.stream()
            .filter(JsonElement::isJsonPrimitive)
            .map(JsonElement::getAsString)
            .anyMatch(family -> carried.contains(family)
                || (family.equals("player") && passenger instanceof Player));
    }

    /** `on_rider_enter_event` runs on the entity, with the rider as the other, as somebody gets on. */
    final void boarded(Entity rider) {
        String event = Goals.event(mount.components().live("minecraft:rideable"), "on_rider_enter_event");
        if (event != null) EntityEvents.trigger(mount, event, rider);
    }

    /** `on_rider_exit_event` runs on the entity, with the rider as the other, as somebody gets off. */
    final void left(Entity rider) {
        String event = Goals.event(mount.components().live("minecraft:rideable"), "on_rider_exit_event");
        if (event != null) EntityEvents.trigger(mount, event, rider);
    }

    /**
     * Where a rider getting off is put, or null for Java's own search for ground beside the entity.
     * `dismount_mode` set to `on_top_center` puts it on top of the entity's box, in the middle.
     */
    final Vec3 dismountOnTop() {
        return "on_top_center".equals(mount.components().text("minecraft:rideable", "dismount_mode"))
            ? new Vec3(mount.getX(), mount.getBoundingBox().maxY, mount.getZ()) : null;
    }

    /**
     * Getting on, which is what using a rideable entity comes to once nothing the player holds was
     * for it. Bedrock offers the seat on the entity's interact button; one the player may not take,
     * by `family_types`, a full set of seats or `minecraft:behavior.player_ride_tamed`, is not offered.
     */
    final boolean mountedBy(Player player) {
        return mount.components().has("minecraft:rideable") && !player.isPassenger() && admits(player)
            && player.startRiding(mount);
    }

    /**
     * Takes on board whatever is touching the entity and may ride it, which `pull_in_entities` asks
     * for. Java's boat pulls in the same way: a living thing narrower than the boat, never a player.
     */
    final void pullIn() {
        if (!mount.components().has("minecraft:rideable")
            || !mount.components().flag("minecraft:rideable", "pull_in_entities", false)) {
            return;
        }
        mount.level().getEntities(mount, mount.getBoundingBox().inflate(PULL_REACH, 0, PULL_REACH),
                touching -> touching instanceof LivingEntity
                    && !(touching instanceof Player) && !touching.isPassenger() && !touching.hasPassenger(mount))
            .stream()
            .filter(this::admits)
            .forEach(touching -> touching.startRiding(mount));
    }

    /** How far past its own box the entity reaches for something to pull in, which is Java's boat's. */
    private static final double PULL_REACH = 0.2;

    /**
     * Puts the riders `minecraft:addrider` names on the entity's back, once it is in the world.
     *
     * Each rider has to be spawned rather than declared, and an entity that is still being built has
     * nowhere to put one, so this waits for the entity's first tick in a level with the component
     * live. Mojang lists the riders under `riders`, as many as the entity has seats for; an older
     * pack names one rider in `entity_type` beside its `spawn_event`. A rider no seat is left for is
     * not spawned at all.
     */
    final void addRiders() {
        JsonObject component = mount.components().live("minecraft:addrider");
        if (component == null || carriesRider) return;
        if (!(mount.level() instanceof ServerLevel level)) return;

        carriesRider = true;
        List<JsonElement> riders = component.has("riders") ? Json.list(component, "riders") : List.of(component);
        riders.stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .forEach(rider -> carry(level, Json.text(rider, "entity_type", null),
                Json.text(rider, "spawn_event", null)));
    }

    private void carry(ServerLevel level, String named, String spawnEvent) {
        EntityType<?> type = named == null ? null : AddonEntities.typeOf(named);
        Entity rider = type == null ? null : PlatformMobs.createMob(type, level);
        if (rider == null || !admits(rider)) return;

        PlatformMobs.placeAt(rider, mount.getX(), mount.getY(), mount.getZ(), mount.getYRot(), 0f);
        level.addFreshEntity(rider);
        rider.startRiding(mount);
        if (spawnEvent != null) EntityEvents.trigger(rider, spawnEvent, mount);
    }

    private boolean carriesRider;

    /** `minecraft:underwater_mount_breathing` keeps a rider's air up for as long as they stay on. */
    final void breatheForRider() {
        if (!mount.components().has("minecraft:underwater_mount_breathing")) return;

        mount.getPassengers().stream()
            .filter(LivingEntity.class::isInstance)
            .map(LivingEntity.class::cast)
            .forEach(rider -> rider.setAirSupply(rider.getMaxAirSupply()));
    }

    /**
     * The seat a rider sits in, or null where the pack describes none for it.
     *
     * `seats` is one seat or a list of them. A seat is in use while the number of riders lies between
     * its `min_rider_count` and its `max_rider_count`, and the riders take the seats in use in the
     * order the pack lists them, the first aboard the first: Mojang's boat lists one seat for a rider
     * alone and two more for a pair. A seat stating no `max_rider_count` takes any number.
     */
    private JsonObject of(Entity rider) {
        List<Entity> riders = mount.getPassengers();
        int index = riders.indexOf(rider);
        if (index < 0) return null;

        List<JsonObject> inUse = Json.list(mount.components().live("minecraft:rideable"), "seats").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .filter(seat -> Json.number(seat, "min_rider_count", 0) <= riders.size()
                && riders.size() <= Json.number(seat, "max_rider_count", Integer.MAX_VALUE))
            .toList();
        return index < inUse.size() ? inUse.get(index) : null;
    }

    /**
     * Works out how far each rider's seat turns it from the way the entity faces, which Bedrock
     * evaluates every tick as that seat's `rotate_rider_by`, and tells every client watching.
     *
     * The expression is asked as the rider, so `query.trade_tier` and `query.has_any_family` answer
     * for whoever sits there. It runs before the entity's own scripts, with the rider already moved
     * onto the seat, and its temporaries are the ones every other expression on the server reads: a
     * pack hands what it learnt about a rider to its mount's scripts that way, keyed by where the two
     * stand.
     *
     * A player turns itself on its own client, which is why each turn is sent: the client faces its
     * player by it in {@link #face} the way the server faces any other rider.
     */
    final void turn() {
        Map<Integer, Float> now = new HashMap<>();
        Set<UUID> aboard = new HashSet<>();
        for (Entity rider : mount.getPassengers()) {
            aboard.add(rider.getUUID());
            JsonObject seat = of(rider);
            JsonElement turn = seat == null ? null : seat.get("rotate_rider_by");
            if (turn == null || turn.isJsonNull()) continue;

            mount.positionRider(rider);
            now.put(rider.getId(), parsed.computeIfAbsent(turn, MolangParser::parse).asFloat(questions(rider)));
        }
        questions.keySet().retainAll(aboard);

        turns.keySet().stream().filter(rider -> !now.containsKey(rider)).toList()
            .forEach(rider -> send(rider, Float.NaN));
        now.entrySet().stream().filter(entry -> !entry.getValue().equals(turns.get(entry.getKey())))
            .forEach(entry -> send(entry.getKey(), entry.getValue()));
        turns.clear();
        turns.putAll(now);
    }

    private void send(int rider, float turn) {
        PlayerLookup.tracking(mount).forEach(player -> Channels.sendSeatTurn(player, mount.getId(), rider, turn));
    }

    /** Tells a player who starts watching the entity how its seats turn the riders on it now. */
    public void sendTo(ServerPlayer player) {
        turns.forEach((rider, turn) -> Channels.sendSeatTurn(player, mount.getId(), rider, turn));
    }

    /** What the server says a seat turns one rider by, a number that is not one when nothing does. */
    public void accept(int rider, float turn) {
        if (Float.isNaN(turn)) turns.remove(rider);
        else turns.put(rider, turn);
    }

    /** What a seat's expression is answered with about one rider, kept while it stays aboard. */
    private MolangEnvironment questions(Entity rider) {
        AnimationPlayer asked = questions.computeIfAbsent(rider.getUUID(), id -> {
            AnimationPlayer fresh = new AnimationPlayer(null, rider);
            AddonState state = ServerSession.stateOf(rider);
            fresh.environment().setQueries(new EntityQueries(rider, fresh, EntityQueries.Drawn.NONE,
                () -> state == null ? Map.of() : state.properties(id), false));
            if (state != null) fresh.environment().shareTemporaries(state.temporaries());
            return fresh;
        });
        asked.environment().setLifeTime(rider.tickCount / (float) BedrockUnits.TICKS_PER_SECOND);
        return asked.environment();
    }

    /**
     * Faces a rider the way its seat turns it, and keeps it within `lock_rider_rotation` degrees of
     * that where the seat states a limit.
     */
    final void face(Entity rider) {
        Float turn = turns.get(rider.getId());
        if (turn == null) return;

        float facing = mount.getYRot() + turn;
        if (rider instanceof LivingEntity living) living.setYBodyRot(facing);

        JsonObject seat = of(rider);
        JsonElement lock = seat == null ? null : seat.get("lock_rider_rotation");
        if (lock == null || !lock.isJsonPrimitive() || !lock.getAsJsonPrimitive().isNumber()) return;

        float off = Mth.wrapDegrees(rider.getYRot() - facing);
        float kept = Math.max(-(float) Json.number(lock, 0), Math.min(off, (float) Json.number(lock, 0)));
        rider.yRotO += kept - off;
        rider.setYRot(rider.getYRot() + kept - off);
        rider.setYHeadRot(rider.getYRot());
    }
}
