package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockUnits;
import at.ioexception.mcaddon.bedrock.behaviour.DamageCause;
import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.AddonBlocks;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.registry.AddonItems;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import at.ioexception.mcaddon.state.AddonState;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

import static at.ioexception.mcaddon.bedrock.behaviour.ServerEntityDefinition.flag;

/**
 * The components that watch for something and fire an event when it happens, and what each keeps
 * between two looks.
 *
 * Bedrock has no Java equivalent for these: they are evaluators rather than goals. A pack leans on
 * them heavily, so without them an entity has its models and none of its reactions.
 *
 * Every one is read off the live set rather than off the definition, because a sensor is how a pack
 * arms a reaction it wants for a while: eighteen of the nineteen `minecraft:timer` declarations in
 * Mojang's own behaviour pack sit inside a component group, and a sensor read from the definition
 * runs for an entity whose group is off and never runs for one whose group brought it in.
 */
public final class Sensors {
    /**
     * How often the sensors other than the environment and entity sensors are evaluated. The rate
     * the Bedrock client asks those others at was not read.
     *
     * It is also the half second a hurt entity is invulnerable for, so a sensor that hurts something
     * lands once per window and needs no pacing of its own. A sensor reading a rate Bedrock states
     * per tick converts it through `BedrockUnits`, because asking a per-tick number once per
     * interval is a tenth of what the pack wrote.
     */
    public static final int INTERVAL_TICKS = 10;

    /** The widest a `minecraft:block_sensor` may watch, which bounds the search a break costs. */
    private static final int BLOCK_SENSOR_REACH = 32;

    /** Whether any loaded pack watches blocks at all, so a break costs nothing when none does. */
    private static Boolean watchingBlocks;

    private final AddonEntity owner;
    /**
     * When each subsensor's cooldown runs out, in ticks of the entity's own age. Bedrock counts the
     * cooldown per subsensor rather than per entity.
     */
    private final Map<String, Integer> readyAt = new HashMap<>();
    /** The `single_use` triggers that have fired, which stay spent across sessions. */
    private final Set<String> spent = new HashSet<>();
    /**
     * When `minecraft:timer` fires, in the level's game time. Bedrock keeps it across a save and lets
     * it run on while the chunk is unloaded, so the deadline is saved rather than the entity's age.
     */
    private long timerDue = -1;
    private int schedulerDueTick = -1;
    private int calmAtTick = -1;
    /**
     * How long the entity has been out of water and rain, for `minecraft:drying_out_timer`. Bedrock
     * keeps the count across a save and counts only while the entity is loaded.
     */
    private int dryTicks;
    /** The `minecraft:damage_sensor` body `damageTriggers` was read from, compared by identity. */
    private JsonObject damageSensor;
    private List<DamageTrigger> damageTriggers = List.of();
    /** The `minecraft:entity_sensor` body `subsensors` was read from, compared by identity. */
    private JsonObject entitySensor;
    private List<Subsensor> subsensors = List.of();

    Sensors(AddonEntity owner) {
        this.owner = owner;
    }

    final void tick() {
        AddonState state = ServerHooks.state();
        if (owner.definition() == null || state == null) return;

        target(state);
        timer(state);
        scheduler(state);
        hurtOnCondition(state);
        dryingOut(state);
        spawnEntity(state);
        calmDown(state);
    }

    /**
     * `minecraft:environment_sensor` and `minecraft:entity_sensor`, which the Bedrock client
     * evaluates on every tick of every entity carrying them.
     */
    final void everyTick() {
        AddonState state = ServerHooks.state();
        if (owner.definition() == null || state == null) return;

        environment(state);
        nearby(state);
    }

    /** True the first time a `single_use` trigger asks, and false for every ask after it. */
    public boolean spend(String key) {
        return spent.add(key);
    }

    /** Files what the sensors keep between sessions into the entry the entity keeps under its uuid. */
    final void writeTo(JsonObject saved) {
        if (!spent.isEmpty()) {
            JsonArray used = new JsonArray();
            spent.forEach(used::add);
            saved.add("spent", used);
        }
        if (timerDue >= 0) saved.addProperty("timer_due", timerDue);
        if (dryTicks > 0) saved.addProperty("dry_ticks", dryTicks);
    }

    final void readFrom(JsonObject saved) {
        spent.clear();
        Json.list(saved, "spent").forEach(key -> spent.add(key.getAsString()));
        timerDue = saved.has("timer_due") ? saved.get("timer_due").getAsLong() : -1;
        dryTicks = saved.has("dry_ticks") ? saved.get("dry_ticks").getAsInt() : 0;
    }

    /**
     * `minecraft:damage_sensor` is how a pack reacts to its entity being hurt, and false when a
     * matching trigger says the blow does not land.
     *
     * A trigger's filters run with the damage's source as the other party, so a pack can tell a fall
     * from a player's sword without the damage itself carrying that meaning. A pack makes its entity
     * immune to one kind of harm this way without making it immune to everything.
     */
    public boolean letsDamageLand(net.minecraft.world.damagesource.DamageSource source, float amount) {
        AddonState state = ServerHooks.state();
        if (owner.definition() == null || state == null) return true;

        JsonObject sensor = owner.components().live("minecraft:damage_sensor");
        if (sensor == null) return true;
        if (sensor != damageSensor) {
            damageSensor = sensor;
            damageTriggers = damageTriggers(sensor);
        }

        Filter.Context context = new Filter.Context(owner,
            source.getEntity() == null ? owner : source.getEntity(), null, state, source, amount);
        boolean lands = true;
        for (DamageTrigger trigger : damageTriggers) {
            if (!trigger.cause().matches(source) || !trigger.filter().matches(context)) continue;

            lands &= trigger.dealsDamage();
            if (trigger.event() != null) EntityEvents.trigger(owner, trigger.event(), source.getEntity(), state);
        }
        return lands;
    }

    /** One trigger of a damage sensor, read once for each body the component comes with. */
    private record DamageTrigger(DamageCause cause, Filter filter, String event, boolean dealsDamage) {
    }

    /** A trigger naming a cause that is not Bedrock's is left out, as it would never match. */
    private static List<DamageTrigger> damageTriggers(JsonObject sensor) {
        return Json.list(sensor, "triggers").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .map(trigger -> {
                DamageCause cause = DamageCause.named(Json.text(trigger, "cause", "all"));
                JsonObject onDamage = trigger.getAsJsonObject("on_damage");
                return cause == null ? null : new DamageTrigger(cause,
                    Filter.parse(onDamage == null ? null : onDamage.get("filters")),
                    onDamage == null ? null : Json.text(onDamage, "event", null),
                    !trigger.has("deals_damage") || dealsDamage(trigger.get("deals_damage")));
            })
            .filter(java.util.Objects::nonNull)
            .toList();
    }

    /** Bedrock writes this as a boolean, or as one of `yes`, `no` and `no_but_side_effects`. */
    private static boolean dealsDamage(JsonElement value) {
        if (!value.isJsonPrimitive()) return true;
        if (value.getAsJsonPrimitive().isBoolean()) return value.getAsBoolean();
        return !value.getAsString().startsWith("no");
    }

    /**
     * `minecraft:angry` keeps the entity angry for the time it names and then calms it down again.
     *
     * The event a pack names is what removes the group, so the count has to end even for an entity
     * nothing provokes again: without it a bee stung once stays angry for as long as it lives.
     * `duration_delta` spreads the calm over a crowd so a swarm does not settle on the same tick.
     */
    private void calmDown(AddonState state) {
        JsonObject angry = owner.components().live("minecraft:angry");
        if (angry == null) {
            calmAtTick = -1;
            return;
        }

        if (calmAtTick < 0) {
            double seconds = Json.number(angry, "duration", 25);
            double spread = Json.number(angry, "duration_delta", 0);
            calmAtTick = owner.tickCount + BedrockUnits.ticks(seconds
                + (spread > 0 ? ThreadLocalRandom.current().nextDouble(-spread, spread) : 0));
            return;
        }
        if (owner.tickCount < calmAtTick) return;

        calmAtTick = -1;
        raise(Goals.event(angry, "calm_event"), null, state);
    }

    /**
     * `minecraft:spawn_entity` has an entity produce another entity, or an item, of its own accord.
     *
     * The wait is in seconds and randomised between its two bounds, which is what keeps a group of
     * the same entity from all producing something on the same tick.
     */
    private void spawnEntity(AddonState state) {
        JsonObject component = owner.components().live("minecraft:spawn_entity");
        if (component == null || !(owner.level() instanceof ServerLevel level)) return;

        int index = 0;
        for (JsonElement element : Json.list(component, "entities")) {
            String key = "spawn_entity:" + index++;
            if (!element.isJsonObject()) continue;
            JsonObject spawn = element.getAsJsonObject();

            if (!Filter.parse(spawn.get("filters")).matches(new Filter.Context(owner, owner, null, state))) {
                continue;
            }
            if (!due(spawn)) continue;
            if (flag(spawn, "single_use", false) && !spend(key)) continue;

            produce(level, spawn, state);
        }
    }

    /**
     * Whether this evaluation is the one the pack's wait lands on.
     *
     * A chance per evaluation rather than a countdown per entity: it needs no state of its own and
     * averages out to the wait the pack asked for.
     */
    private static boolean due(JsonObject spawn) {
        double minimum = Json.number(spawn, "min_wait_time", 300);
        double maximum = Json.number(spawn, "max_wait_time", 600);
        double expected = BedrockUnits.ticks(Math.max(1, (minimum + maximum) / 2)) / (double) INTERVAL_TICKS;
        return ThreadLocalRandom.current().nextDouble() <= 1 / expected;
    }

    public void produce(ServerLevel level, JsonObject spawn, AddonState state) {
        String sound = Json.text(spawn, "spawn_sound", null);
        if (sound != null) play(level, sound);

        int count = Math.max(1, (int) Json.number(spawn, "num_to_spawn", 1));
        String item = Json.text(spawn, "spawn_item", null);
        if (item != null) {
            drop(level, item, count, Json.text(spawn, "spawn_item_event", null), state);
            return;
        }

        String identifier = Json.text(spawn, "spawn_entity", null);
        EntityType<?> type = identifier == null ? null : AddonEntities.typeOf(identifier);
        if (type == null) {
            if (identifier != null) GapReport.current().unsupported("spawn_entity " + identifier);
            return;
        }

        String event = Json.text(spawn, "spawn_event", null);
        for (int i = 0; i < count; i++) {
            Entity spawned = Platform.createMob(type, level);
            if (spawned == null) return;

            Platform.placeAt(spawned, owner.getX(), owner.getY(), owner.getZ(), owner.getYRot(), 0);
            level.addFreshEntity(spawned);
            if (flag(spawn, "should_leash", false)) Platform.leashTo(spawned, owner);
            if (event != null) EntityEvents.trigger(spawned, event, owner, state);
        }
    }

    /** `spawn_item` is the other half of the same component: an egg, a scute, a shed feather. */
    private void drop(ServerLevel level, String name, int count, String event, AddonState state) {
        Item item = AddonItems.named(name);
        if (item == null) {
            GapReport.current().unsupported("spawn_entity item " + name);
            return;
        }

        ItemEntity dropped = new ItemEntity(level, owner.getX(), owner.getY() + 0.5, owner.getZ(),
            new ItemStack(item, count));
        level.addFreshEntity(dropped);
        if (event != null) EntityEvents.trigger(owner, event, dropped, state);
    }

    private void play(ServerLevel level, String sound) {
        Identifier id = Identifier.tryParse(sound.contains(":") ? sound : "minecraft:" + sound);
        if (id == null) return;

        BuiltInRegistries.SOUND_EVENT.getOptional(id).ifPresent(event ->
            level.playSound(null, owner.getX(), owner.getY(), owner.getZ(), event, SoundSource.NEUTRAL, 1, 1));
    }

    /**
     * `minecraft:drying_out_timer` counts how long an entity has been out of water and rain.
     *
     * The count goes back to nothing the moment the entity is wet again, and which event that
     * raises depends on whether the drying had finished: one event for interrupting it, another for
     * recovering from having dried out. A splash water bottle can take time off the count too.
     */
    private void dryingOut(AddonState state) {
        JsonObject component = owner.components().live("minecraft:drying_out_timer");
        if (component == null) return;

        int total = BedrockUnits.ticks(Json.number(component, "total_time", 0));
        if (owner.isInWaterOrRain()) {
            if (dryTicks <= 0) return;

            String event = dryTicks >= total
                ? Goals.event(component, "recover_after_dried_out_event")
                : Goals.event(component, "stopped_drying_out_event");
            dryTicks = 0;
            raise(event, null, state);
            return;
        }

        dryTicks += INTERVAL_TICKS;
        if (dryTicks >= total && dryTicks - INTERVAL_TICKS < total) {
            raise(Goals.event(component, "dried_out_event"), null, state);
        }
    }

    /** Hurts the entity once it has been out of the liquid it belongs in for the whole of `total_time`. */
    final void dryOut() {
        if (!owner.components().has("minecraft:drying_out_timer") || owner.isInWaterOrRain()) return;
        if (!(owner.level() instanceof ServerLevel level)) return;

        int allowed = Goals.ticks(owner.components().live("minecraft:drying_out_timer"), "total_time", 0);
        if (dryTicks < allowed) return;

        Platform.hurt(owner, level, owner.damageSources().dryOut(), 1);
    }

    /** Java's own reach for a splash that lands: four blocks across and two up, then four in a sphere. */
    public static void refillAround(Entity bottle) {
        bottle.level().getEntitiesOfClass(AddonEntity.class, bottle.getBoundingBox().inflate(4, 2, 4)).stream()
            .filter(drying -> drying.distanceToSqr(bottle) < 16)
            .forEach(drying -> drying.sensors().refill());
    }

    /**
     * Takes `water_bottle_refill_time` off the drying count, as a splash water bottle that lands on
     * the entity does, and raises `recover_after_dried_out_event` when that ends a finished drying.
     */
    private void refill() {
        JsonObject timer = owner.components().live("minecraft:drying_out_timer");
        if (timer == null) return;

        boolean wasDry = dryTicks >= Goals.ticks(timer, "total_time", 0);
        dryTicks = Math.max(0, dryTicks - Goals.ticks(timer, "water_bottle_refill_time", 0));
        if (wasDry && dryTicks < Goals.ticks(timer, "total_time", 0)) {
            raise(Goals.event(timer, "recover_after_dried_out_event"), null, ServerHooks.state());
        }
    }

    /**
     * `minecraft:scheduler` fires its events when their filters hold, which a pack uses for the
     * things that should happen at a time of day or in certain weather.
     *
     * The delay fields hold it back between runs, so a pack's villager schedule is not re-decided
     * every time the sensors come round.
     */
    private void scheduler(AddonState state) {
        JsonObject scheduler = owner.components().live("minecraft:scheduler");
        if (scheduler == null || owner.tickCount < schedulerDueTick) return;

        int low = BedrockUnits.ticks(Json.number(scheduler, "min_delay_secs", 0));
        int high = BedrockUnits.ticks(Json.number(scheduler, "max_delay_secs", 0));
        schedulerDueTick = owner.tickCount + low
            + (high > low ? ThreadLocalRandom.current().nextInt(high - low) : 0);

        for (JsonElement element : Json.list(scheduler, "scheduled_events")) {
            if (!element.isJsonObject()) continue;
            JsonObject scheduled = element.getAsJsonObject();
            String event = Goals.event(scheduled, "event");
            if (event == null) continue;

            if (Filter.parse(scheduled.get("filters")).matches(new Filter.Context(owner, owner, null, state))) {
                raise(event, null, state);
                return;
            }
        }
    }

    /**
     * `minecraft:hurt_on_condition` is how a pack makes its entity take damage from where it is.
     *
     * `damage_per_tick` is the damage of one hit rather than a rate: every vanilla entity writes
     * four against lava, and four is what lava takes off in both editions each time it lands. What
     * paces it is the half second a hurt entity is invulnerable for, which is also the interval this
     * runs on.
     */
    private void hurtOnCondition(AddonState state) {
        JsonObject component = owner.components().live("minecraft:hurt_on_condition");
        if (component == null || !(owner.level() instanceof ServerLevel level)) return;

        for (JsonElement element : Json.list(component, "damage_conditions")) {
            if (!element.isJsonObject()) continue;
            JsonObject condition = element.getAsJsonObject();
            if (!Filter.parse(condition.get("filters")).matches(new Filter.Context(owner, owner, null, state))) {
                continue;
            }

            DamageCause cause = DamageCause.named(Json.text(condition, "cause", "none"));
            Platform.hurt(owner, level,
                (cause == null ? DamageCause.NONE : cause).source(level.registryAccess(), null),
                (float) Json.number(condition, "damage_per_tick", 1));
        }
    }

    /**
     * `minecraft:timer` fires its event after a delay, and again if it loops.
     *
     * The delay is a number, a range to pick from, or a weighted list of choices, which is how a
     * pack staggers a crowd of the same entity rather than having all of them act on the same tick.
     */
    private void timer(AddonState state) {
        JsonObject timer = owner.components().live("minecraft:timer");
        // A group leaving takes the count with it, so the group arriving again starts a fresh wait
        // rather than firing at once on a deadline the entity passed while the timer was off.
        if (timer == null) {
            timerDue = -1;
            return;
        }

        String event = Goals.event(timer, "time_down_event");
        if (event == null) return;

        long now = owner.level().getGameTime();
        if (timerDue < 0) {
            timerDue = now + delay(timer);
            return;
        }
        if (now < timerDue) return;

        EntityEvents.trigger(owner, event, null, state);
        timerDue = flag(timer, "looping", true) ? now + delay(timer) : Long.MAX_VALUE;
    }

    /**
     * `time` is seconds, as a number or as the range to pick from.
     *
     * `randomInterval` is what decides whether a range is rolled or its low end is taken every time,
     * and `random_time_choices` replaces the range outright with a weighted list.
     */
    private static int delay(JsonObject timer) {
        List<JsonElement> choices = Json.list(timer, "random_time_choices");
        if (!choices.isEmpty()) return BedrockUnits.ticks(weighted(choices));

        JsonElement time = timer.get("time");
        if (time == null) return 20;
        if (time.isJsonPrimitive()) return BedrockUnits.ticks(Json.number(timer, "time", 1));
        if (!time.isJsonArray() || time.getAsJsonArray().size() < 2) return 20;

        double low = Json.number(time.getAsJsonArray().get(0), 1);
        double high = Json.number(time.getAsJsonArray().get(1), low);
        if (!flag(timer, "randomInterval", true)) return BedrockUnits.ticks(low);
        return BedrockUnits.ticks(low + ThreadLocalRandom.current().nextDouble() * (high - low));
    }

    private static double weighted(List<JsonElement> choices) {
        double total = choices.stream()
            .filter(JsonElement::isJsonObject)
            .mapToDouble(choice -> Json.number(choice.getAsJsonObject(), "weight", 1))
            .sum();
        if (total <= 0) return 1;

        double roll = ThreadLocalRandom.current().nextDouble() * total;
        for (JsonElement choice : choices) {
            if (!choice.isJsonObject()) continue;
            roll -= Json.number(choice.getAsJsonObject(), "weight", 1);
            if (roll <= 0) return Json.number(choice.getAsJsonObject(), "value", 1);
        }
        return 1;
    }

    /** `minecraft:environment_sensor` fires an event whenever its own filters hold. */
    private void environment(AddonState state) {
        JsonObject sensor = owner.components().live("minecraft:environment_sensor");
        if (sensor == null) return;

        for (JsonElement element : Json.list(sensor, "triggers")) {
            if (!element.isJsonObject()) continue;
            JsonObject trigger = element.getAsJsonObject();
            String event = Json.text(trigger, "event", null);
            if (event == null) continue;

            if (Filter.parse(trigger.get("filters")).matches(new Filter.Context(owner, owner, null, state))) {
                EntityEvents.trigger(owner, event, null, state);
            }
        }
    }

    /**
     * Fires the events a pack asked for when its target comes within reach, or leaves it.
     *
     * Bedrock measures both distances from the entity's own target rather than from anything nearby,
     * so an entity with nothing to hunt raises neither. `must_see` is what separates a creeper that
     * stops swelling because the player walked away from one that lost sight of them.
     */
    private void target(AddonState state) {
        JsonObject sensor = owner.components().live("minecraft:target_nearby_sensor");
        if (sensor == null || owner.getTarget() == null) return;

        LivingEntity target = owner.getTarget();
        double distance = owner.distanceTo(target);
        double inside = Json.number(sensor, "inside_range", 1);
        double outside = Json.number(sensor, "outside_range", 5);
        boolean seen = !flag(sensor, "must_see", false) || owner.hasLineOfSight(target);

        String lost = Goals.event(sensor, "on_vision_lost_inside_range");
        if (distance <= inside && !seen && lost != null) {
            EntityEvents.trigger(owner, lost, target, state);
            return;
        }

        String near = Goals.event(sensor, "on_inside_range");
        String far = Goals.event(sensor, "on_outside_range");
        if (near != null && distance <= inside && seen) {
            EntityEvents.trigger(owner, near, target, state);
        } else if (far != null && distance >= outside) {
            EntityEvents.trigger(owner, far, target, state);
        }
    }

    /**
     * `minecraft:entity_sensor` fires when enough of something matching its filters is close enough.
     *
     * The big entities in a real pack carry dozens of these, so the box query is one per subsensor
     * rather than one per candidate, and a subsensor naming a cooldown is skipped outright while it
     * is still running. Only a subsensor that fired starts its cooldown.
     */
    private void nearby(AddonState state) {
        JsonObject sensor = owner.components().live("minecraft:entity_sensor");
        if (sensor == null) return;
        if (sensor != entitySensor) {
            entitySensor = sensor;
            subsensors = Subsensor.readAll(sensor);
        }

        for (Subsensor subsensor : subsensors) {
            Integer due = readyAt.get(subsensor.key());
            if (due != null && owner.tickCount < due) continue;

            found(subsensor, state).ifPresent(other -> {
                if (subsensor.cooldownTicks() > 0) {
                    readyAt.put(subsensor.key(), owner.tickCount + subsensor.cooldownTicks());
                }
                EntityEvents.trigger(owner, subsensor.event(), other, state);
            });
        }
    }

    /**
     * One subsensor of a `minecraft:entity_sensor`, read once per body the entity carries.
     *
     * @param cooldownTicks nothing where the subsensor names no cooldown, at least a tick where it does
     */
    private record Subsensor(String key, String event, boolean playersOnly, boolean relative, double horizontal,
        double vertical, double yOffset, Filter filter, int required, int allowed, int cooldownTicks) {
        static List<Subsensor> readAll(JsonObject sensor) {
            boolean playersOnly = flag(sensor, "find_players_only", false);
            boolean relative = flag(sensor, "relative_range", false);
            List<Subsensor> read = new java.util.ArrayList<>();
            List<JsonElement> elements = Json.list(sensor, "subsensors");
            for (int index = 0; index < elements.size(); index++) {
                if (!elements.get(index).isJsonObject()) continue;
                JsonObject subsensor = elements.get(index).getAsJsonObject();
                String event = Json.text(subsensor, "event", null);
                if (event == null) continue;

                double horizontal = reach(subsensor.get("range"), 0, 10);
                read.add(new Subsensor("entity_sensor:" + index, event, playersOnly, relative, horizontal,
                    reach(subsensor.get("range"), 1, horizontal), Json.number(subsensor, "y_offset", 0),
                    Filter.parse(subsensor.get("event_filters")), (int) Json.number(subsensor, "minimum_count", 1),
                    (int) Json.number(subsensor, "maximum_count", Integer.MAX_VALUE),
                    subsensor.has("cooldown") ? Math.max(1, (int) (Json.number(subsensor, "cooldown", 0) * 20)) : 0));
            }
            return List.copyOf(read);
        }
    }

    /**
     * The first entity a subsensor counts, when it counted as many as the pack asked for.
     *
     * `minimum_count` of zero with a `maximum_count` of zero is how a pack asks about the absence of
     * something, so the count has to be bounded from above as well as below, and the answer may be
     * present with nothing in it.
     */
    private Optional<Entity> found(Subsensor subsensor, AddonState state) {
        double horizontal = subsensor.horizontal();
        double vertical = subsensor.vertical();
        if (subsensor.relative()) {
            horizontal += owner.getBbWidth() / 2;
            vertical += owner.getBbHeight() / 2;
        }

        AABB box = owner.getBoundingBox().inflate(horizontal, vertical, horizontal).move(0, subsensor.yOffset(), 0);
        List<? extends Entity> candidates;
        if (!subsensor.playersOnly()) {
            candidates = owner.level().getEntities(owner, box);
        } else if (owner.level().players().stream().anyMatch(player -> player.getBoundingBox().intersects(box))) {
            candidates = owner.level().getEntitiesOfClass(Player.class, box);
        } else {
            // A box no player reaches holds none, which spares the walk through every section it covers.
            candidates = List.of();
        }

        int found = 0;
        Entity first = null;
        for (Entity candidate : candidates) {
            if (!subsensor.filter().matches(new Filter.Context(owner, candidate, candidate, state))) continue;

            found++;
            if (first == null) first = candidate;
            if (found > subsensor.allowed()) return Optional.empty();
        }
        return found >= subsensor.required()
            ? Optional.of(first == null ? owner : first) : Optional.empty();
    }

    /** `range` is a number or a pair of horizontal and vertical reach. */
    private static double reach(JsonElement range, int part, double fallback) {
        if (range == null) return fallback;
        if (!range.isJsonArray()) return Json.number(range, fallback);
        if (range.getAsJsonArray().size() <= part) return fallback;
        return Json.number(range.getAsJsonArray().get(part), fallback);
    }

    /**
     * `minecraft:block_sensor` tells an entity that a block it cares about was broken near it.
     *
     * A break is common and a box query is not free, so the first one asks whether any loaded pack
     * watches blocks at all, and every break after that costs nothing when none does.
     */
    public static void blockBroken(Level level, Player breaker, BlockPos pos, BlockState broken) {
        if (!(level instanceof ServerLevel)) return;
        if (watchingBlocks == null) watchingBlocks = AddonEntities.anyDeclares("minecraft:block_sensor");
        if (!watchingBlocks) return;

        AddonState state = ServerHooks.state();
        if (state == null) return;

        String name = AddonBlocks.identifierOf(broken);
        level.getEntitiesOfClass(AddonEntity.class, new AABB(pos).inflate(BLOCK_SENSOR_REACH))
            .forEach(entity -> entity.sensors().heard(pos, name, breaker, state));
    }

    /** Raises the `on_break` events whose `block_list` names a block broken within `sensor_radius`. */
    private void heard(BlockPos pos, String block, Player breaker, AddonState state) {
        JsonObject sensor = owner.components().live("minecraft:block_sensor");
        if (sensor == null) return;

        double radius = Json.number(sensor, "sensor_radius", 16);
        if (owner.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > radius * radius) return;
        if (!Filter.parse(sensor.get("sources")).matches(new Filter.Context(owner, breaker, null, state))) return;

        for (JsonElement element : Json.list(sensor, "on_break")) {
            if (!element.isJsonObject()) continue;
            JsonObject rule = element.getAsJsonObject();

            boolean named = Json.list(rule, "block_list").stream()
                .filter(JsonElement::isJsonPrimitive)
                .anyMatch(listed -> block.equals(AddonBlocks.identifierOf(listed.getAsString())));
            if (!named) continue;

            raise(Json.text(rule, "on_block_broken", null), breaker, state);
        }
    }

    private void raise(String event, Entity other, AddonState state) {
        if (event != null) EntityEvents.trigger(owner, event, other, state);
    }
}
