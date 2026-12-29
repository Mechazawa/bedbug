package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockPotions;
import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * What an add-on entity's blow and shot do beyond Java's own: the knockback presets, the ailment
 * `minecraft:attack` names, a blow a shield turned away, and the projectile `minecraft:shooter` names.
 */
final class Combat {
    /** What one point of the blocked knockback Bedrock states is worth as a Java velocity. */
    private static final double BLOCKED_KNOCKBACK = 0.1;

    private final AddonEntity attacker;

    Combat(AddonEntity attacker) {
        this.attacker = attacker;
    }

    /** Follows up a swing at the target, which landed when `hit` is true. */
    final void swungAt(Entity target, boolean hit) {
        if (hit) knockBack(target);
        if (hit && target instanceof LivingEntity struck) afflict(struck);
        blockedBy(target);
    }

    /**
     * Throws the target the way `minecraft:apply_knockback_rules` asks, where Java's knockback would be.
     *
     * Bedrock lists presets and picks the first whose conditions hold, which is how a drowned pushes
     * a swimmer under rather than back.
     */
    private void knockBack(Entity target) {
        attacker.components().list("minecraft:apply_knockback_rules", "presets").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .filter(preset -> !Json.flag(preset, "check_if_target_is_immersed_in_water", false) || target.isInWater())
            .findFirst()
            .ifPresent(preset -> {
                double flat = Json.number(preset, "horizontal_power", 0.4);
                double up = Json.number(preset, "vertical_power", 0.4);
                double ceiling = Json.number(preset, "vertical_velocity_cap", Double.MAX_VALUE);

                Vec3 away = target.position().subtract(attacker.position()).normalize();
                Vec3 thrown = target.getDeltaMovement().add(away.x * flat, up, away.z * flat);
                target.setDeltaMovement(thrown.x, Math.min(thrown.y, ceiling), thrown.z);
            });
    }

    /**
     * Gives what the entity hit the ailment `minecraft:attack` names, for `effect_duration` seconds
     * or for good when the pack writes `infinite`, at `effect_amplifier`.
     */
    private void afflict(LivingEntity struck) {
        JsonObject attack = attacker.components().live("minecraft:attack");
        Identifier effect = EntityEvents.effect(Json.text(attack, "effect_name", null));
        if (effect == null) return;

        int ticks = "infinite".equals(Json.text(attack, "effect_duration", null))
            ? MobEffectInstance.INFINITE_DURATION
            : Goals.ticks(attack, "effect_duration", 0);
        if (ticks == 0) return;
        PlatformMobs.addEffect(struck, effect, ticks, (int) Json.number(attack, "effect_amplifier", 0), false, true);
    }

    /**
     * What `minecraft:ravager_blocked` does to an entity whose blow a shield turned away.
     *
     * Bedrock throws the entity back and picks one of the reactions the pack weighted, which is how
     * a ravager comes to stand there stunned. Java answers whether the target was blocking and
     * leaves what follows to whoever swung.
     */
    private void blockedBy(Entity target) {
        JsonObject body = attacker.components().live("minecraft:ravager_blocked");
        if (body == null || !(target instanceof LivingEntity living) || !living.isBlocking()) return;

        double thrown = Json.number(body, "knockback_strength", 3);
        Vec3 away = attacker.position().subtract(target.position()).normalize();
        attacker.setDeltaMovement(attacker.getDeltaMovement().add(away.x * thrown * BLOCKED_KNOCKBACK, 0,
            away.z * thrown * BLOCKED_KNOCKBACK));

        List<JsonObject> choices = Json.list(body, "reaction_choices").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .toList();
        double roll = attacker.getRandom().nextDouble()
            * choices.stream().mapToDouble(choice -> Json.number(choice, "weight", 1)).sum();
        for (JsonObject choice : choices) {
            roll -= Json.number(choice, "weight", 1);
            if (roll > 0) continue;

            attacker.fire(Goals.event(choice, "value"));
            return;
        }
    }

    /**
     * Whatever the pack's shooter component names, thrown at what the entity is hunting.
     *
     * `minecraft:shooter` names the projectile by its entity id, which is either one of the game's
     * own, aimed on Java's arc for a bow, or one the pack declared, which flies on the arc its own
     * `minecraft:projectile` describes.
     */
    final void shoot(ServerLevel level, LivingEntity target) {
        // The first of `projectiles` whose filters hold stands in for the shooter's own `def` and
        // `aux_val`, and may drop the target once it is thrown, as a witch's healing potion does.
        JsonObject shooter = attacker.components().live("minecraft:shooter");
        // A magic shot waits out a drink, as Java's witch throws nothing while it drinks.
        if (Json.flag(shooter, "magic", false) && attacker.isUsingItem()) return;
        Filter.Context context = new Filter.Context(attacker, target, target);
        JsonObject chosen = Json.list(shooter, "projectiles").stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .filter(entry -> Goals.filter(entry, "filters").matches(context))
            .findFirst()
            .orElse(shooter);
        if (Json.flag(chosen, "lose_target", false)) attacker.setTarget(null);
        String named = Json.text(chosen, "def", null);
        EntityType<?> type = AddonEntities.typeOf(named == null ? "minecraft:arrow" : named);
        Entity shot = type == null ? null : PlatformMobs.createMob(type, level);
        if (shot instanceof AddonEntity own && own.fireAt(attacker, target)) return;
        if (!(shot instanceof Projectile projectile)) return;

        PlatformMobs.placeAt(projectile, attacker.getX(), attacker.getEyeY() - 0.1, attacker.getZ(),
            attacker.getYRot(), attacker.getXRot());
        projectile.setOwner(attacker);

        double toX = target.getX() - attacker.getX();
        double toY = target.getY(0.3333) - projectile.getY();
        double toZ = target.getZ() - attacker.getZ();
        double flat = Math.sqrt(toX * toX + toZ * toZ);
        projectile.shoot(toX, toY + flat * 0.2, toZ, 1.6f, 6f);
        // `aux_val` is Bedrock's potion number plus one, and a tipped arrow carries an eighth of
        // the potion's time, in both editions.
        if (projectile instanceof Arrow arrow) {
            BedrockPotions.numbered((int) Json.number(chosen, "aux_val", -1) - 1)
                .ifPresent(potion -> potion.getEffects().forEach(effect -> arrow.addEffect(
                    new MobEffectInstance(effect.getEffect(), Math.max(1, effect.getDuration() / 8),
                        effect.getAmplifier(), effect.isAmbient(), effect.isVisible()))));
        }

        attacker.playSound(SoundEvents.SKELETON_SHOOT, 1f, 1f / (attacker.getRandom().nextFloat() * 0.4f + 0.8f));
        level.addFreshEntity(projectile);
    }
}
