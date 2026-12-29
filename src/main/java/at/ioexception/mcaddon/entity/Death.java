package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.registry.AddonEntityType;
import at.ioexception.mcaddon.server.VanillaEvents;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

/**
 * What an add-on entity's pack makes of its death: the ender dragon's long death, what it leaves
 * where it fell and the blast `minecraft:explode` sets off.
 */
final class Death {
    /** How long the ender dragon takes to die, which is ten times what an ordinary mob takes. */
    private static final int DRAGON_DEATH_TICKS = 200;
    private static final int DRAGON_DEATH_BEAM_INTERVAL = 5;
    private static final float DRAGON_DEATH_SPIN = 20f;
    private static final double DRAGON_DEATH_RISE = 0.03;

    private final AddonEntity mob;

    Death(AddonEntity mob) {
        this.mob = mob;
    }

    /**
     * `minecraft:behavior.dragondeath` is the long death the ender dragon dies; false where the
     * entity dies Java's own death.
     *
     * A goal gets no tick at zero health, and the dragon's own death is not a goal either:
     * `EnderDragon` overrides `LivingEntity.tickDeath`, which every living entity carries. An
     * entity a pack gave this behaviour rises and spins for the dragon's two hundred ticks,
     * throwing the same beams, instead of falling over in twenty.
     */
    final boolean dieAsTheDragon() {
        if (!mob.components().has("minecraft:behavior.dragondeath")) return false;

        mob.deathTime++;
        mob.setYRot(mob.getYRot() + DRAGON_DEATH_SPIN);
        mob.setPos(mob.getX(), mob.getY() + DRAGON_DEATH_RISE, mob.getZ());
        if (mob.level() instanceof ServerLevel level && mob.deathTime % DRAGON_DEATH_BEAM_INTERVAL == 0) {
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER,
                mob.getRandomX(1), mob.getRandomY(), mob.getRandomZ(1), 1, 0, 0, 0, 0);
        }
        if (mob.deathTime >= DRAGON_DEATH_TICKS) mob.remove(Entity.RemovalReason.KILLED);
        return true;
    }

    /**
     * `minecraft:spawn_on_death` leaves other entities where this one fell, `self` being its own kind.
     *
     * `born` makes each arrive the way a bred one does; `spawned` and `summoned` both arrive spawned.
     */
    final void leaveBehind(ServerLevel level, DamageSource source) {
        JsonObject spawning = mob.components().live("minecraft:spawn_on_death");
        if (spawning == null || !Filter.parse(spawning.get("filters")).matches(
            new Filter.Context(mob, source.getEntity(), source.getEntity()))) {
            return;
        }

        String named = Json.text(spawning, "entity_to_spawn", "self");
        EntityType<?> type = "self".equals(named) ? mob.getType() : AddonEntities.typeOf(named);
        if (type == null) {
            AddonEntityType.gapsOf(mob.getType()).undeclared("minecraft:spawn_on_death entity " + named);
            return;
        }

        int low = (int) Goals.low(spawning, "additional_spawn_range", 0);
        int high = (int) Goals.high(spawning, "additional_spawn_range", low);
        int extra = Goals.between(mob.getRandom(), low, high);
        int amount = (int) Json.number(spawning, "spawn_amount", 1) + extra;
        boolean born = "born".equals(Json.text(spawning, "spawn_method", "spawned"));
        boolean inheritsName = Json.flag(spawning, "inherit_parent_name", true) && mob.hasCustomName();
        for (int i = 0; i < amount; i++) {
            Entity child = PlatformMobs.createMob(type, level);
            if (child == null) return;

            PlatformMobs.placeAt(child, mob.getX(), mob.getY(), mob.getZ(), mob.getYRot(), 0f);
            if (inheritsName) child.setCustomName(mob.getCustomName());
            if (born) VanillaEvents.bred(child);
            level.addFreshEntity(child);
        }
    }

    /**
     * `minecraft:explode` goes off where the entity was.
     *
     * Bedrock describes the fuse as well as the power, and a fuse only matters while the entity is
     * still alive to count it; what a pack uses this for is the blast, which is what happens here.
     */
    final void explode(ServerLevel level) {
        JsonObject explode = mob.components().live("minecraft:explode");
        if (explode != null) new Blast(mob, explode, level).goOff(level);
    }
}
