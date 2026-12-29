package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockUnits;
import at.ioexception.mcaddon.bedrock.behaviour.DamageCause;
import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.registry.AddonBlocks;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What an add-on entity does to the blocks and mobs around it on each sensor pass: the blocks
 * `minecraft:break_blocks` breaks, the effect `minecraft:mob_effect` hands out, the blow of
 * `minecraft:area_attack`, the block `minecraft:trail` leaves and the crops `minecraft:grows_crop`
 * ripens.
 */
final class Surroundings {
    private final AddonEntity mob;
    private int effectReadyAt;
    private int areaAttackReadyAt;
    /** How many crops the entity may still ripen, counted down from the component's own charges. */
    private int cropCharges = -1;

    Surroundings(AddonEntity mob) {
        this.mob = mob;
    }

    /** Runs after the effect handout and before the area attack, which reads the home it holds. */
    final void tick(Home home) {
        if (!(mob.level() instanceof ServerLevel level)) return;

        breakBlocks(level);
        giveEffect();
        home.hold();
        attackAround(level);
        leaveTrail(level);
        growCrops(level);
    }

    /**
     * Breaks the blocks a pack listed as the entity walks into them.
     *
     * `minecraft:break_blocks` is how Bedrock describes a mob that leaves a hole behind it. The
     * entity's own box is what decides which blocks those are, so nothing is searched for.
     */
    private void breakBlocks(ServerLevel level) {
        Set<String> wanted = mob.components().list("minecraft:break_blocks", "breakable_blocks").stream()
            .filter(JsonElement::isJsonPrimitive)
            .map(named -> AddonBlocks.identifierOf(named.getAsString()))
            .collect(Collectors.toSet());
        if (wanted.isEmpty()) return;

        BlockPos.betweenClosedStream(mob.getBoundingBox().inflate(0.2))
            .filter(at -> wanted.contains(AddonBlocks.identifierOf(level.getBlockState(at))))
            .map(BlockPos::immutable)
            .toList()
            .forEach(at -> level.destroyBlock(at, true, mob));
    }

    /**
     * Hands out the effect `minecraft:mob_effect` names to whatever comes close enough.
     *
     * Bedrock states the effect, how far it reaches and how long it lasts, and applies it to
     * everything the component's filters allow. The entity itself is never one of them. Once it has
     * handed the effect out it waits `cooldown_time` seconds before the next, and under `ambient`
     * the effect shows the faint particles of a beacon's.
     */
    private void giveEffect() {
        JsonObject live = mob.components().live("minecraft:mob_effect");
        if (live == null || mob.tickCount < effectReadyAt) return;

        String effect = Json.text(live, "mob_effect", null);
        Identifier id = effect == null ? null : Identifier.tryParse(
            effect.contains(":") ? effect : "minecraft:" + effect);
        if (id == null) return;

        double range = Json.number(live, "effect_range", 0.2);
        int seconds = (int) Json.number(live, "effect_time", 10);
        Filter filter = Goals.filter(live, "entity_filter");
        boolean ambient = Json.flag(live, "ambient", false);
        long given = nearby(range, filter).stream()
            .filter(nearby -> PlatformMobs.addEffect(nearby, id, seconds * 20, 0, ambient, true))
            .count();
        if (given > 0) effectReadyAt = mob.tickCount + Goals.ticks(live, "cooldown_time", 0);
    }

    /**
     * Hurts whatever is standing against the entity, which is what `minecraft:area_attack` does.
     *
     * `damage_per_tick` is the damage of one hit rather than a rate: a large magma cube writes six
     * and hits for six, the same six Java deals. It runs on the sensor pass, and after a hit waits
     * `damage_cooldown` seconds before the next; with none, what paces it is the half second a hurt
     * entity is invulnerable for, which is also the sensor interval.
     */
    private void attackAround(ServerLevel level) {
        JsonObject attack = mob.components().live("minecraft:area_attack");
        if (attack == null || mob.tickCount < areaAttackReadyAt) return;

        double range = Json.number(attack, "damage_range", 0.2);
        float damage = (float) Json.number(attack, "damage_per_tick", 2);
        List<LivingEntity> struck = nearby(range, Goals.filter(attack, "entity_filter"));
        // Mojang's documentation names `none` for a cause that is missing or not Bedrock's. Whether the
        // blow names the entity is `use_self_as_damage_source`'s to say, whatever the cause.
        DamageCause cause = DamageCause.named(Json.text(attack, "cause", "none"));
        Holder<DamageType> type = (cause == null ? DamageCause.NONE : cause)
            .source(level.registryAccess(), null).typeHolder();
        DamageSource dealt = WordedDamageSource.worded(
            Json.flag(attack, "use_self_as_damage_source", true)
                ? new DamageSource(type, mob, mob)
                : new DamageSource(type),
            Json.text(attack, "death_message_override", null));
        struck.forEach(nearby -> PlatformMobs.hurt(nearby, level, dealt, damage));
        if (!struck.isEmpty()) areaAttackReadyAt = mob.tickCount + Goals.ticks(attack, "damage_cooldown", 0);
    }

    /** The living entities within `range` of the entity's box that the filter passes, never itself. */
    private List<LivingEntity> nearby(double range, Filter filter) {
        return mob.level().getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(range),
            nearby -> nearby != mob && filter.matches(new Filter.Context(mob, nearby, nearby)));
    }

    /**
     * Leaves a block behind as the entity moves, the way `minecraft:trail` describes.
     *
     * Bedrock spawns the block under the entity while its own filters hold, which is how a pack
     * makes something freeze the water it swims over or scorch the ground it walks on.
     */
    private void leaveTrail(ServerLevel level) {
        JsonObject live = mob.components().live("minecraft:trail");
        if (live == null) return;

        String named = Json.text(live, "block_type", null);
        BlockState trail = named == null ? null : AddonBlocks.stateOf(named, Map.of());
        if (trail == null) return;

        if (!Filter.parse(live.get("spawn_filter")).matches(new Filter.Context(mob, mob, null))) return;

        BlockPos spot = mob.blockPosition().offset(trailOffset(live));
        if (spot.equals(mob.blockPosition()) && !trail.getCollisionShape(level, spot).isEmpty()) return;
        if (!level.getBlockState(spot).canBeReplaced()) return;

        level.setBlockAndUpdate(spot, trail);
    }

    private Vec3i trailOffset(JsonObject live) {
        JsonElement stated = live.get("spawn_offset");
        if (stated == null || !stated.isJsonArray() || stated.getAsJsonArray().size() < 3) return Vec3i.ZERO;

        JsonArray axes = stated.getAsJsonArray();
        double right = Math.clamp(Json.number(axes.get(0), 0), -16, 16);
        int up = (int) Math.clamp(Json.number(axes.get(1), 0), -16, 16);
        double forward = Math.clamp(Json.number(axes.get(2), 0), -16, 16);
        double yaw = Math.toRadians(mob.yBodyRot);
        return new Vec3i(
            (int) Math.round(-Math.sin(yaw) * forward - Math.cos(yaw) * right),
            up,
            (int) Math.round(Math.cos(yaw) * forward - Math.sin(yaw) * right));
    }

    /**
     * Ripens the crop the entity is standing on, which is what `minecraft:grows_crop` does.
     *
     * `chance` is per tick of the entity and `charges` is how many crops it may ripen before the
     * component is spent, which is what stops one bee turning a whole field over. Java already knows
     * what growing means for every block that can be given bone meal, so the block decides rather
     * than a table of crops.
     */
    private void growCrops(ServerLevel level) {
        if (!mob.components().has("minecraft:grows_crop")) return;

        if (cropCharges < 0) cropCharges = (int) mob.components().number("minecraft:grows_crop", "charges", 10);
        if (cropCharges == 0) return;

        double chance = mob.components().number("minecraft:grows_crop", "chance", 0);
        if (mob.getRandom().nextDouble() > BedrockUnits.chanceOverTicks(chance, Sensors.INTERVAL_TICKS)) return;

        BlockPos at = mob.blockPosition();
        BlockState state = level.getBlockState(at);
        if (!(state.getBlock() instanceof BonemealableBlock crop)) return;
        if (!PlatformMobs.canBonemeal(crop, level, at, state)) return;

        PlatformMobs.bonemeal(crop, level, mob.getRandom(), at, state);
        cropCharges--;
    }
}
