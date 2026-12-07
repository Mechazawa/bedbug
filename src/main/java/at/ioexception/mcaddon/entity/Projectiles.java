package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.ServerEntityDefinition;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/**
 * `minecraft:projectile` flying, and what it does where it lands.
 *
 * Java keeps flying and hitting in `Projectile`, a class a mob cannot also be, and none of what the
 * component describes needs that class: a ballistic arc is a velocity scaled by an inertia each
 * tick with a gravity taken off it, and a hit is the ray between two positions,
 * `ProjectileUtil.getHitResultOnMoveVector`, which asks about blocks and entities alike. Both are
 * done here on the entity the pack declared, so an entity a pack shoots out of
 * `minecraft:shooter` behaves like the projectile its own definition says it is.
 */
public final class Projectiles {
    private static final double DEFAULT_POWER = 1.3;
    private static final double DEFAULT_GRAVITY = 0.05;
    private static final double DEFAULT_INERTIA = 0.99;
    private static final double DEFAULT_LIQUID_INERTIA = 0.6;
    private static final double DEFAULT_ON_FIRE_SECONDS = 5;
    private static final int DEFAULT_OWNER_IMMUNITY_TICKS = 5;
    private static final double HOMING_PULL = 0.2;

    private final AddonEntity mob;

    /** What the projectile has already hit, which it passes through from then on. */
    private final Set<Entity> struck = new java.util.HashSet<>();

    /** Whoever fired it, which is what its own damage names and what it may not hit at first. */
    private LivingEntity shooter;
    private int flownFor;
    private boolean stuck;

    private Projectiles(AddonEntity mob) {
        this.mob = mob;
    }

    /**
     * Null for an entity that is no projectile as it is made, which is its top level then.
     *
     * Being a projectile is what the entity is built as, since Java's mob physics and goals step
     * aside for it from the start. Every field is read from the live component as it is needed, so a
     * group restating the component, as Mojang's arrow does for each way it is fired, counts.
     */
    public static Projectiles tryFrom(AddonEntity mob) {
        return mob.components().has("minecraft:projectile") ? new Projectiles(mob) : null;
    }

    /** The live `minecraft:projectile`, or an empty one while a group has taken it away. */
    private JsonObject body() {
        return java.util.Objects.requireNonNullElseGet(mob.components().live("minecraft:projectile"),
            JsonObject::new);
    }

    private JsonObject onHit() {
        JsonElement hits = body().get("on_hit");
        return hits != null && hits.isJsonObject() ? hits.getAsJsonObject() : new JsonObject();
    }

    /** Where on the shooter the projectile starts, which Bedrock names by number. */
    public Vec3 muzzle(LivingEntity from) {
        double height = switch ((int) ServerEntityDefinition.number(body(), "anchor", 0)) {
            case 1 -> from.getEyeHeight();
            case 2 -> from.getBbHeight() / 2;
            default -> 0;
        };
        java.util.List<JsonElement> offset = Json.list(body(), "offset");
        Vec3 shift = offset.size() < 3 ? Vec3.ZERO
            : new Vec3(offset.get(0).getAsDouble(), offset.get(1).getAsDouble(),
                offset.get(2).getAsDouble());
        return from.position().add(0, height, 0).add(shift);
    }

    public LivingEntity shooter() {
        return shooter;
    }

    /** Whether the shot is aimed at what the shooter is hunting rather than straight ahead. */
    public boolean aimsAtTarget() {
        return ServerEntityDefinition.flag(body(), "shoot_target", true);
    }

    /**
     * Sends the projectile off along an aim, spread by the inaccuracy the pack asked for.
     *
     * `angle_offset` tilts the whole shot up, and the two uncertainty numbers widen it the way
     * Bedrock widens a skeleton's: a base the difficulty then eats into.
     */
    public void launch(LivingEntity from, Vec3 aim, float difficulty) {
        shooter = from;
        double spread = Math.max(0, ServerEntityDefinition.number(body(), "uncertainty_base", 0)
            - difficulty * ServerEntityDefinition.number(body(), "uncertainty_multiplier", 0));
        double tilt = Math.toRadians(ServerEntityDefinition.number(body(), "angle_offset", 0));
        Vec3 pointed = aim.normalize().add(0, Math.sin(tilt), 0).normalize()
            .scale(ServerEntityDefinition.number(body(), "power", DEFAULT_POWER));
        net.minecraft.util.RandomSource random = mob.getRandom();
        mob.setDeltaMovement(pointed.add(
            random.triangle(0, spread * 0.0075), random.triangle(0, spread * 0.0075),
            random.triangle(0, spread * 0.0075)));
        mob.setNoGravity(true);
        play(Json.text(body(), "shoot_sound", null));
    }

    /**
     * One tick of flight: the ray to where it is going, then the arc.
     *
     * A projectile stuck in the ground stops asking either question, which is what
     * `stick_in_ground` means and what keeps an arrow lying in a wall rather than sliding down it.
     */
    public void tick() {
        if (stuck || !(mob.level() instanceof ServerLevel level)) return;

        flownFor++;
        HitResult hit = sweep(level, water(level, ProjectileUtil.getHitResultOnMoveVector(mob, this::mayHit)));
        if (hit.getType() != HitResult.Type.MISS) strike(level, hit);
        if (stuck || mob.isRemoved()) return;

        Vec3 movement = mob.getDeltaMovement();
        if (ServerEntityDefinition.flag(body(), "homing", false) && mob.getTarget() != null) {
            movement = movement.add(mob.getTarget().getEyePosition().subtract(mob.position())
                .normalize().scale(HOMING_PULL * movement.length()));
        }
        // `isolated_physics` keeps the arc off the path every other entity moves along. Turned
        // off, the projectile is moved the way Java moves any entity: stopped by what it collides
        // with and slowed by the blocks that hold back whatever is inside them, such as a cobweb.
        if (ServerEntityDefinition.flag(body(), "isolated_physics", true)) {
            mob.setPos(mob.position().add(movement));
        } else {
            mob.move(net.minecraft.world.entity.MoverType.SELF, movement);
        }
        double inertia = mob.isInWater()
            ? ServerEntityDefinition.number(body(), "liquid_inertia", DEFAULT_LIQUID_INERTIA)
            : ServerEntityDefinition.number(body(), "inertia", DEFAULT_INERTIA);
        mob.setDeltaMovement(movement.scale(inertia)
            .subtract(0, ServerEntityDefinition.number(body(), "gravity", DEFAULT_GRAVITY), 0));
    }

    /**
     * Under `hit_water` the surface of water is a block the projectile meets where the ray met
     * nothing nearer, and it stops there as one stuck in the ground does.
     */
    private HitResult water(ServerLevel level, HitResult ray) {
        if (!ServerEntityDefinition.flag(body(), "hit_water", false)) return ray;

        Vec3 from = mob.position();
        BlockHitResult surface = level.clip(new net.minecraft.world.level.ClipContext(from,
            from.add(mob.getDeltaMovement()), net.minecraft.world.level.ClipContext.Block.COLLIDER,
            net.minecraft.world.level.ClipContext.Fluid.WATER, mob));
        if (surface.getType() == HitResult.Type.MISS || !inWater(surface)) return ray;
        if (ray.getType() != HitResult.Type.MISS
            && ray.getLocation().distanceToSqr(from) <= surface.getLocation().distanceToSqr(from)) {
            return ray;
        }
        return surface;
    }

    /**
     * The nearest entity the projectile's box sweeps through this tick, short of any block the ray
     * met. Bedrock hits with the box, and the ray from the projectile's feet alone lets it fly
     * straight through a mob standing in its way.
     */
    private HitResult sweep(ServerLevel level, HitResult ray) {
        if (ray.getType() == HitResult.Type.ENTITY) return ray;

        Vec3 from = mob.position();
        double blocked = ray.getType() == HitResult.Type.MISS
            ? Double.MAX_VALUE : ray.getLocation().distanceToSqr(from);
        return level.getEntities(mob, mob.getBoundingBox().expandTowards(mob.getDeltaMovement()), this::mayHit)
            .stream()
            .filter(other -> other.distanceToSqr(from) < blocked)
            .min(java.util.Comparator.comparingDouble(other -> other.distanceToSqr(from)))
            .<HitResult>map(EntityHitResult::new)
            .orElse(ray);
    }

    /**
     * Whether the projectile registers a hit on this entity.
     *
     * `ignored_entities` names what it passes through, and a shooter is safe from its own shot for
     * the few ticks it takes to leave the barrel, which is what stops a bow hurting its holder.
     */
    private boolean mayHit(Entity other) {
        if (other == mob || !other.isPickable() || struck.contains(other)) return false;
        if (other == shooter
            && flownFor <= ServerEntityDefinition.number(body(), "owner_launch_immunity_ticks",
                DEFAULT_OWNER_IMMUNITY_TICKS)) {
            return false;
        }
        Identifier named = BuiltInRegistries.ENTITY_TYPE.getKey(other.getType());
        return Json.list(body(), "ignored_entities").stream()
            .filter(JsonElement::isJsonPrimitive)
            .map(JsonElement::getAsString)
            .noneMatch(ignored -> ignored.equals(named.toString()) || ignored.equals(named.getPath()));
    }

    /**
     * What a blow does to the projectile in flight, answering whether the blow is spent on that
     * rather than on hurting it. The component is read from the live set, so a group can change it.
     *
     * `destroy_on_hurt` removes the projectile and `stop_on_hurt` stops it dead. `reflect_on_hurt`
     * sends it off the way the attacker faces at the speed it had, the attacker's own from then on,
     * once `reflect_immunity` seconds of flight have passed, which is how a ghast's fireball is
     * batted back; Java's own fireballs turn the same way. `crit_particle_on_hurt` marks the blow
     * with a critical hit's sparks.
     */
    public boolean struck(net.minecraft.world.damagesource.DamageSource source) {
        JsonObject live = mob.components().live("minecraft:projectile");
        if (live == null || !(mob.level() instanceof ServerLevel level)) return false;

        if (ServerEntityDefinition.flag(live, "crit_particle_on_hurt", false)) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT, mob.getX(), mob.getY(0.5),
                mob.getZ(), HURT_SPARKS, 0.1, 0.1, 0.1, 0);
        }
        if (ServerEntityDefinition.flag(live, "destroy_on_hurt", false)) {
            mob.discard();
            return true;
        }
        if (ServerEntityDefinition.flag(live, "stop_on_hurt", false)) {
            mob.setDeltaMovement(Vec3.ZERO);
            return true;
        }

        Entity attacker = source.getEntity();
        if (attacker == null || !ServerEntityDefinition.flag(live, "reflect_on_hurt", false)) return false;
        if (flownFor < ServerEntityDefinition.number(live, "reflect_immunity", 0) * Goals.TICKS_PER_SECOND) {
            return false;
        }

        mob.setDeltaMovement(attacker.getLookAngle().scale(mob.getDeltaMovement().length()));
        if (attacker instanceof LivingEntity living) shooter = living;
        return true;
    }

    /** How many sparks a blow on a projectile throws off, which is what Java throws off a crit. */
    private static final int HURT_SPARKS = 8;

    private void strike(ServerLevel level, HitResult blow) {
        HitResult hit = passengerStruck(blow);
        if (hit instanceof EntityHitResult on && on.getEntity() instanceof LivingEntity target) {
            struck.add(target);
            hitEntity(target);
            channel(level, target);
        } else if (hit instanceof BlockHitResult on) {
            hitBlock(on);
        }
        scatterParticles(level, hit, hit instanceof EntityHitResult);
        puff(level, hit.getLocation());
        splash(level, hit);
        CloudOnHit cloud = CloudOnHit.tryFrom(onHit());
        if (cloud != null) {
            cloud.spawn(level, hit.getLocation(), shooter,
                (int) ServerEntityDefinition.number(body(), "potion_effect", -1));
        }
        grantExperience(level, hit.getLocation());
        fireEvent(hit);
        if (onHit().has("remove_on_hit")) mob.discard();
    }

    /**
     * Under `hit_nearest_passenger` a blow on a vehicle carrying anyone lands on the rider nearest
     * the point struck instead.
     */
    private HitResult passengerStruck(HitResult hit) {
        if (!(hit instanceof EntityHitResult on) || !on.getEntity().isVehicle()
            || !ServerEntityDefinition.flag(body(), "hit_nearest_passenger", false)) {
            return hit;
        }

        Vec3 at = hit.getLocation();
        return on.getEntity().getPassengers().stream()
            .min(java.util.Comparator.comparingDouble(rider -> rider.distanceToSqr(at)))
            .<HitResult>map(rider -> new EntityHitResult(rider, at))
            .orElse(hit);
    }

    /**
     * Under `lightning` a hit in a thunderstorm calls a bolt down on what was struck, where it stands
     * under the open sky, as Java's channeling trident does.
     */
    private void channel(ServerLevel level, LivingEntity target) {
        if (!ServerEntityDefinition.flag(body(), "lightning", false) || !level.isThundering()
            || !level.canSeeSky(target.blockPosition())) {
            return;
        }

        net.minecraft.world.entity.EntityType<?> type = at.ioexception.mcaddon.registry.AddonEntities
            .typeOf("minecraft:lightning_bolt");
        Entity bolt = type == null ? null : Platform.createMob(type, level);
        if (!(bolt instanceof net.minecraft.world.entity.LightningBolt lightning)) return;

        Platform.placeAt(lightning, target.getX(), target.getY(), target.getZ(), 0f, 0f);
        if (shooter instanceof net.minecraft.server.level.ServerPlayer player) lightning.setCause(player);
        level.addFreshEntity(lightning);
    }

    /**
     * `particle` names a legacy particle shown where the projectile hit. Its default, `iconcrack`,
     * breaks the item a thrown item is drawn as, and an add-on projectile is drawn as no item, so it
     * shows nothing.
     */
    private void puff(ServerLevel level, Vec3 where) {
        String named = Json.text(body(), "particle", "iconcrack");
        if (named.equals("iconcrack") || named.equals("none")) return;

        net.minecraft.core.particles.ParticleOptions particle =
            at.ioexception.mcaddon.client.render.BedrockParticles.vanilla(named);
        if (particle == null) {
            at.ioexception.mcaddon.pack.GapReport.current().unsupported("minecraft:projectile particle " + named);
            return;
        }
        level.sendParticles(particle, where.x, where.y, where.z, PUFF_PARTICLES, 0, 0, 0, 0);
    }

    /** What Java's snowball throws off where it lands. */
    private static final int PUFF_PARTICLES = 8;

    /**
     * Hurts what the projectile hit, then sends it on, back or down.
     *
     * Under `should_bounce` it bounces back off an entity the blow did not hurt, or off one no blow
     * can, at a tenth of its speed as Java's arrow does. Otherwise it stops at the first entity it
     * hits, dropping where it struck as Java's trident does, unless `multiple_targets` lets it fly
     * on to the next.
     */
    private void hitEntity(LivingEntity struck) {
        play(Json.text(body(), "hit_sound", null));
        applyEffect(struck);
        JsonObject damage = onHit().getAsJsonObject("impact_damage");
        boolean hurt = damage != null && damaged(damage, struck);
        if (damage == null || hurt) {
            burn(struck, ServerEntityDefinition.flag(body(), "catch_fire", false) || onHit().has("catch_fire")
                || hurt && ServerEntityDefinition.flag(damage, "catch_fire", false));
        }
        if (hurt && ServerEntityDefinition.flag(damage, "destroy_on_hit", false)) {
            mob.discard();
            return;
        }

        JsonObject live = body();
        String bounce = Json.text(live, "should_bounce", "no");
        if ("if_no_damage_dealt".equals(bounce) && !hurt
            || "if_invulnerable".equals(bounce) && struck.isInvulnerable()) {
            mob.setDeltaMovement(mob.getDeltaMovement().scale(BOUNCE));
        } else if (!ServerEntityDefinition.flag(live, "multiple_targets", false)) {
            mob.setDeltaMovement(mob.getDeltaMovement().multiply(DROP));
        }
    }

    private static final double BOUNCE = -0.1;

    /** What Java's trident keeps of its speed after it hits, which leaves it falling where it struck. */
    private static final Vec3 DROP = new Vec3(-0.01, -0.1, -0.01);

    /** Rolls the damage range the pack wrote and deals it, with the knockback it asked for. */
    private boolean damaged(JsonObject damage, LivingEntity struck) {
        String family = Json.text(damage, "filter", null);
        if (family != null && !at.ioexception.mcaddon.bedrock.behaviour.Families.of(struck).contains(family)) {
            return false;
        }

        double low = Goals.low(damage, "damage", 0);
        double high = Goals.high(damage, "damage", low);
        float dealt = (float) (low + mob.getRandom().nextDouble() * Math.max(0, high - low)
            + ServerEntityDefinition.number(damage, "power_multiplier", 0) * mob.getDeltaMovement().length());
        if (!Platform.hurt(struck, (ServerLevel) mob.level(),
            mob.level().damageSources().mobProjectile(mob, shooter), dealt)) {
            return false;
        }
        if (ServerEntityDefinition.flag(damage, "knockback", false)) {
            Vec3 away = mob.getDeltaMovement().normalize();
            struck.push(away.x, 0.1, away.z);
        }
        return true;
    }

    private void burn(LivingEntity struck, boolean alight) {
        if (!alight) return;

        struck.setRemainingFireTicks((int) (ServerEntityDefinition.number(body(), "on_fire_time",
            DEFAULT_ON_FIRE_SECONDS)
            * Goals.TICKS_PER_SECOND));
    }

    /** `mob_effect` writes one of the game's effects into whoever was hit. */
    private void applyEffect(LivingEntity struck) {
        JsonObject effect = onHit().getAsJsonObject("mob_effect");
        String named = effect == null ? null : Json.text(effect, "effect", null);
        Identifier id = named == null ? null : Identifier.tryParse(
            named.contains(":") ? named : "minecraft:" + named);
        if (id == null) return;

        Platform.addEffect(struck, id, (int) ServerEntityDefinition.number(effect, "durationnormal", 0),
            (int) ServerEntityDefinition.number(effect, "amplifier", 0), false, true);
    }

    /**
     * `potion_effect` makes the projectile a thrown potion: whoever stands within `splash_range`
     * of the impact takes the potion's effects, less the further out they stand.
     *
     * That is Java's splash rule with the pack's radius in place of four blocks: the share an entity
     * takes is one less its distance over the range, whoever was hit directly takes all of it, and
     * a lasting effect's duration is scaled by the share while an instant one is applied at it.
     */
    private void splash(ServerLevel level, HitResult hit) {
        net.minecraft.world.item.alchemy.Potion potion = at.ioexception.mcaddon.bedrock.behaviour
            .BedrockPotions.numbered((int) ServerEntityDefinition.number(body(), "potion_effect", -1)).orElse(null);
        if (potion == null) return;

        double range = ServerEntityDefinition.number(body(), "splash_range", DEFAULT_SPLASH_RANGE);
        Vec3 at = hit.getLocation();
        Entity direct = hit instanceof EntityHitResult on ? on.getEntity() : null;
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class,
            new net.minecraft.world.phys.AABB(at, at).inflate(range, range / 2, range))) {
            double distance = Math.sqrt(target.distanceToSqr(at));
            if (!target.isAffectedByPotions() || distance >= range && target != direct) continue;

            double share = target == direct ? 1 : 1 - distance / range;
            for (net.minecraft.world.effect.MobEffectInstance effect : potion.getEffects()) {
                //? if >=26.2 {
                if (effect.getEffect().value().isInstantaneous()) {
                    effect.getEffect().value().applyInstantaneousEffect(level, mob, shooter, target,
                        effect.getAmplifier(), share);
                    continue;
                }
                //?} else {
                /*if (effect.getEffect().value().isInstantenous()) {
                    effect.getEffect().value().applyInstantenousEffect(level, mob, shooter, target,
                        effect.getAmplifier(), share);
                    continue;
                }
                *///?}
                int duration = (int) (share * effect.getDuration() + 0.5);
                if (duration > 20) {
                    target.addEffect(new net.minecraft.world.effect.MobEffectInstance(effect.getEffect(),
                        duration, effect.getAmplifier(), effect.isAmbient(), effect.isVisible()), mob);
                }
            }
        }
    }

    private static final double DEFAULT_SPLASH_RANGE = 4;

    private void hitBlock(BlockHitResult where) {
        play(Json.text(body(), "hit_ground_sound", Json.text(body(), "hit_sound", null)));
        boolean water = ServerEntityDefinition.flag(body(), "hit_water", false) && inWater(where);
        if (!water && !onHit().has("stick_in_ground")) return;

        stuck = true;
        mob.setDeltaMovement(Vec3.ZERO);
        mob.setNoGravity(true);
        mob.setPos(where.getLocation());
    }

    private boolean inWater(BlockHitResult where) {
        return mob.level().getFluidState(where.getBlockPos()).is(net.minecraft.tags.FluidTags.WATER);
    }

    private void scatterParticles(ServerLevel level, HitResult hit, boolean onEntity) {
        JsonObject particles = onHit().getAsJsonObject("particle_on_hit");
        if (particles == null) return;
        if (!ServerEntityDefinition.flag(particles, onEntity ? "on_entity_hit" : "on_other_hit", false)) return;

        Vec3 at = hit.getLocation();
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT, at.x, at.y, at.z,
            (int) ServerEntityDefinition.number(particles, "num_particles", 1), 0.1, 0.1, 0.1, 0);
    }

    private void grantExperience(ServerLevel level, Vec3 at) {
        JsonObject experience = onHit().getAsJsonObject("grant_xp");
        if (experience == null) return;

        int low = (int) ServerEntityDefinition.number(experience, "minXP", 0);
        int high = (int) ServerEntityDefinition.number(experience, "maxXP", low);
        int amount = low + mob.getRandom().nextInt(Math.max(1, high - low + 1));
        if (amount > 0) ExperienceOrb.award(level, at, amount);
    }

    /** `definition_event` fires one of the pack's own events on whoever it named. */
    private void fireEvent(HitResult hit) {
        JsonObject definition = onHit().getAsJsonObject("definition_event");
        JsonObject trigger = definition == null ? null : definition.getAsJsonObject("event_trigger");
        String event = trigger == null ? null : Json.text(trigger, "event", null);
        if (event == null) return;

        Entity struck = hit instanceof EntityHitResult on ? on.getEntity() : null;
        if (ServerEntityDefinition.flag(definition, "affect_projectile", false)) {
            EntityEvents.trigger(mob, event, struck, ServerHooks.state());
        }
        if (ServerEntityDefinition.flag(definition, "affect_target", false) && struck != null) {
            EntityEvents.trigger(struck, event, mob, ServerHooks.state());
        }
        if (ServerEntityDefinition.flag(definition, "affect_shooter", false) && shooter != null) {
            EntityEvents.trigger(shooter, event, mob, ServerHooks.state());
        }
    }

    private void play(String named) {
        if (named == null) return;

        SoundEvent sound = BuiltInRegistries.SOUND_EVENT.getOptional(
            Identifier.tryParse(named.contains(":") ? named : "minecraft:" + named)).orElse(null);
        if (sound != null) mob.playSound(sound, 1f, 1f);
    }
}
