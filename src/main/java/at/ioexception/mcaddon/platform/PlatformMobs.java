package at.ioexception.mcaddon.platform;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.npc.villager.VillagerData;

import java.util.UUID;

/** The calls about entities, mobs and their goals whose spelling differs between versions. */
public final class PlatformMobs {
    private PlatformMobs() {
    }

    public static void kill(Entity entity, ServerLevel level) {
        //? if >=1.21.2 {
        entity.kill(level);
        //?} else {
        /*entity.kill();
        *///?}
    }

    /** Answers whether the blow landed. */
    public static boolean hurt(Entity entity, ServerLevel level, DamageSource source, float amount) {
        //? if >=1.21.2 {
        return entity.hurtServer(level, source, amount);
        //?} else {
        /*return entity.hurt(source, amount);
        *///?}
    }

    /** Sets position and rotation without interpolating from where the entity was. */
    public static void placeAt(Entity entity, double x, double y, double z, float yaw, float pitch) {
        //? if >=26 {
        entity.snapTo(x, y, z, yaw, pitch);
        //?} else {
        /*entity.moveTo(x, y, z, yaw, pitch);
        *///?}
    }

    /**
     * Java's enderman jump: drops to the first block below that stops movement and gives up inside a
     * block or a liquid. 26.3 also takes the blocks to keep clear of, and none are kept clear of here.
     */
    public static boolean randomTeleport(LivingEntity entity, double x, double y, double z) {
        //? if >=26.3 {
        /*return entity.randomTeleport(x, y, z, true, state -> false);
        *///?} else {
        return entity.randomTeleport(x, y, z, true);
        //?}
    }

    /** Puts a rider on a vehicle whether or not the rider could climb on by itself. */
    public static boolean mount(Entity rider, Entity vehicle) {
        //? if >=26 {
        return rider.startRiding(vehicle, true, true);
        //?} else {
        /*return rider.startRiding(vehicle, true);
        *///?}
    }

    public static Entity createMob(EntityType<?> type, ServerLevel level) {
        //? if >=1.21.2 {
        return type.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        //?} else {
        /*return type.create(level);
        *///?}
    }

    /**
     * False when no effect is registered under that id.
     *
     * Three forms rather than two: the effect instance started taking a holder in 1.20.5, and the
     * registry lookup that returns one was `getHolder` until 26 renamed it to `get`.
     */
    public static boolean addEffect(LivingEntity entity, Identifier effect, int duration, int amplifier,
        boolean ambient, boolean particles) {
        effect = javaEffect(effect);
        //? if >=26 {
        return BuiltInRegistries.MOB_EFFECT.get(effect)
            .map(holder -> entity.addEffect(new MobEffectInstance(holder, duration, amplifier, ambient, particles)))
            .orElse(false);
        //?} else if >=1.21 {
        /*return BuiltInRegistries.MOB_EFFECT.getHolder(effect)
            .map(holder -> entity.addEffect(new MobEffectInstance(holder, duration, amplifier, ambient, particles)))
            .orElse(false);
        *///?} else {
        /*net.minecraft.world.effect.MobEffect found = BuiltInRegistries.MOB_EFFECT.get(effect);
        return found != null
            && entity.addEffect(new MobEffectInstance(found, duration, amplifier, ambient, particles));
        *///?}
    }

    private static Identifier javaEffect(Identifier effect) {
        return Identifier.parse(at.ioexception.mcaddon.convert.NameMap.EFFECTS.java(effect.toString()));
    }

    /** Whether the entity currently has that effect. The lookup returns a holder from 1.21. */
    public static boolean hasEffect(LivingEntity entity, Identifier effect) {
        effect = javaEffect(effect);
        //? if >=26 {
        return BuiltInRegistries.MOB_EFFECT.get(effect).map(entity::hasEffect).orElse(false);
        //?} else if >=1.21 {
        /*return BuiltInRegistries.MOB_EFFECT.getHolder(effect).map(entity::hasEffect).orElse(false);
        *///?} else {
        /*net.minecraft.world.effect.MobEffect found = BuiltInRegistries.MOB_EFFECT.get(effect);
        return found != null && entity.hasEffect(found);
        *///?}
    }

    public static boolean removeEffect(LivingEntity entity, Identifier effect) {
        effect = javaEffect(effect);
        //? if >=26 {
        return BuiltInRegistries.MOB_EFFECT.get(effect).map(entity::removeEffect).orElse(false);
        //?} else if >=1.21 {
        /*return BuiltInRegistries.MOB_EFFECT.getHolder(effect).map(entity::removeEffect).orElse(false);
        *///?} else {
        /*net.minecraft.world.effect.MobEffect found = BuiltInRegistries.MOB_EFFECT.get(effect);
        return found != null && entity.removeEffect(found);
        *///?}
    }

    /** The slot the player is holding. It was a public field before 26 gave it an accessor. */
    public static int selectedSlot(ServerPlayer player) {
        //? if >=26 {
        return player.getInventory().getSelectedSlot();
        //?} else {
        /*return player.getInventory().selected;
        *///?}
    }

    /**
     * Who is holding this entity on a lead, or null when nobody is.
     *
     * 1.21 moved being led off `Mob` and onto an interface, so a boat and a leash knot answer for
     * themselves where only a mob used to.
     */
    public static Entity leashHolder(Entity entity) {
        //? if >=1.21 {
        return entity instanceof net.minecraft.world.entity.Leashable led && led.isLeashed()
            ? led.getLeashHolder() : null;
        //?} else {
        /*return entity instanceof net.minecraft.world.entity.Mob led && led.isLeashed()
            ? led.getLeashHolder() : null;
        *///?}
    }

    /** False for an entity that cannot be led at all, which is the answer Bedrock gives. */
    public static boolean leashTo(Entity entity, Entity holder) {
        //? if >=1.21 {
        if (!(entity instanceof net.minecraft.world.entity.Leashable led)) return false;
        //?} else {
        /*if (!(entity instanceof net.minecraft.world.entity.Mob led)) return false;
        *///?}
        led.setLeashedTo(holder, true);
        return true;
    }

    /**
     * Whether a player's lead would go on the entity, which is the question Java asks before tying.
     *
     * 26 asks it of the holder as well, which is where taking a mob off a post is decided; 1.21 asks
     * the entity alone and 1.20.1 asks a mob with the player in hand.
     */
    public static boolean acceptsLead(Entity entity, net.minecraft.world.entity.player.Player player) {
        //? if >=26 {
        return entity instanceof net.minecraft.world.entity.Leashable led
            && led.canHaveALeashAttachedTo(player);
        //?} else if >=1.21 {
        /*return entity instanceof net.minecraft.world.entity.Leashable led
            && led.canHaveALeashAttachedToIt();
        *///?} else {
        /*return entity instanceof net.minecraft.world.entity.Mob led && led.canBeLeashed(player);
        *///?}
    }

    /** Drops the lead where the entity stands, the way shearing one off does. */
    public static boolean unleash(Entity entity) {
        //? if >=26 {
        if (!(entity instanceof net.minecraft.world.entity.Leashable led)) return false;
        led.dropLeash();
        //?} else if >=1.21 {
        /*if (!(entity instanceof net.minecraft.world.entity.Leashable led)) return false;
        led.dropLeash(true, true);
        *///?} else {
        /*if (!(entity instanceof net.minecraft.world.entity.Mob led)) return false;
        led.dropLeash(true, true);
        *///?}
        return true;
    }

    /** The Java slot a saddle sits in, which 26 moved off the horse and onto every entity. */
    public static String saddleSlot() {
        //? if >=26 {
        return "saddle";
        //?} else {
        /*return "horse.saddle";
        *///?}
    }

    /** The Java slot body armour sits in, or null on a version with no slot for it. */
    public static String bodyArmourSlot() {
        //? if >=1.21 {
        return "armor.body";
        //?} else {
        /*return null;
        *///?}
    }

    /**
     * The Java slot a horse's armour and a llama's carpet sit in. Before 1.20.5 that is the horse's
     * own slot rather than one every entity has.
     */
    public static String horseArmourSlot() {
        //? if >=1.21 {
        return "armor.body";
        //?} else {
        /*return "horse.armor";
        *///?}
    }

    /** What a horse wears as armour, which sat in its chest slot before 1.20.5. */
    public static net.minecraft.world.item.ItemStack horseArmourOf(LivingEntity horse) {
        //? if >=1.21 {
        return horse.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.BODY);
        //?} else {
        /*return horse.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST);
        *///?}
    }

    /**
     * A villager's profession by the name its registry holds it under, `none` for one without a job.
     * 1.21.5 made the profession and the type registry holders.
     */
    public static String villagerProfession(VillagerData data) {
        //? if >=1.21.5 {
        return BuiltInRegistries.VILLAGER_PROFESSION.getKey(data.profession().value()).getPath();
        //?} else {
        /*return BuiltInRegistries.VILLAGER_PROFESSION.getKey(data.getProfession()).getPath();
        *///?}
    }

    /** A villager's level, from one for a novice to five for a master. */
    public static int villagerLevel(VillagerData data) {
        //? if >=1.21.5 {
        return data.level();
        //?} else {
        /*return data.getLevel();
        *///?}
    }

    /** The same villager given the profession registered under that name, at that level. */
    public static VillagerData villagerData(VillagerData data, net.minecraft.core.RegistryAccess registries,
        String profession, int level) {
        //? if >=1.21.5 {
        return data.withProfession(registries, ResourceKey.create(
            net.minecraft.core.registries.Registries.VILLAGER_PROFESSION,
            Identifier.withDefaultNamespace(profession))).withLevel(level);
        //?} else {
        /*return data.setProfession(BuiltInRegistries.VILLAGER_PROFESSION.get(
            Identifier.withDefaultNamespace(profession))).setLevel(level);
        *///?}
    }

    /** The biome a villager comes from, by the name its type is registered under. */
    public static String villagerType(VillagerData data) {
        //? if >=1.21.5 {
        return BuiltInRegistries.VILLAGER_TYPE.getKey(data.type().value()).getPath();
        //?} else {
        /*return BuiltInRegistries.VILLAGER_TYPE.getKey(data.getType()).getPath();
        *///?}
    }

    /**
     * How much of a stack's use cooldown is still to run, between nothing and one.
     *
     * 1.21.2 moved the question from the item to the stack, because a cooldown became something a
     * stack's own components can name a group for.
     */
    public static float cooldownLeft(net.minecraft.world.entity.player.Player player,
        net.minecraft.world.item.ItemStack stack) {
        //? if >=1.21.2 {
        return player.getCooldowns().getCooldownPercent(stack, 0f);
        //?} else {
        /*return player.getCooldowns().getCooldownPercent(stack.getItem(), 0f);
        *///?}
    }

    /** The registry id of an active effect. What the instance carries became a holder in 1.21. */
    public static String effectId(net.minecraft.world.effect.MobEffectInstance active) {
        //? if >=1.21 {
        return net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT
            .getKey(active.getEffect().value()).toString();
        //?} else {
        /*return net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT
            .getKey(active.getEffect()).toString();
        *///?}
    }

    /**
     * Ties a mob to a place it will not wander far from.
     *
     * This is what Bedrock's `minecraft:home` and `minecraft:dweller` describe, and Java has had it
     * all along under a name that changed in 26.
     */
    public static void setHome(net.minecraft.world.entity.Mob mob, net.minecraft.core.BlockPos at,
        int radius) {
        //? if >=26 {
        mob.setHomeTo(at, radius);
        //?} else {
        /*mob.restrictTo(at, radius);
        *///?}
    }

    /** How high the mob steps, which 1.21 took off the entity and made an attribute of. */
    public static float stepHeight(net.minecraft.world.entity.Mob mob) {
        //? if >=1.21 {
        return (float) mob.getAttributeValue(
            net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT);
        //?} else {
        /*return mob.maxUpStep();
        *///?}
    }

    /** Sets how high the mob steps, on whichever of the two the version holds it. */
    public static void setStepHeight(net.minecraft.world.entity.Mob mob, float height) {
        //? if >=1.21 {
        net.minecraft.world.entity.ai.attributes.AttributeInstance step = mob.getAttribute(
            net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT);
        if (step != null) step.setBaseValue(height);
        //?} else {
        /*mob.setMaxUpStep(height);
        *///?}
    }

    /** What water costs the mob's pathfinder. The enum naming a kind of ground was renamed in 1.21. */
    public static float waterMalus(net.minecraft.world.entity.Mob mob) {
        //? if >=1.21 {
        return mob.getPathfindingMalus(net.minecraft.world.level.pathfinder.PathType.WATER);
        //?} else {
        /*return mob.getPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.WATER);
        *///?}
    }

    /** Prices water at what Java charges every mob for it, or at nothing. */
    public static void priceWater(net.minecraft.world.entity.Mob mob, boolean avoided) {
        //? if >=1.21 {
        price(mob, avoided, net.minecraft.world.level.pathfinder.PathType.WATER);
        //?} else {
        /*price(mob, avoided, net.minecraft.world.level.pathfinder.BlockPathTypes.WATER);
        *///?}
    }

    /**
     * Prices a block that hurts and the ground beside one at what Java charges for them, or at
     * nothing. 26 renamed the four kinds of ground this covers.
     */
    public static void priceDamagingBlocks(net.minecraft.world.entity.Mob mob, boolean avoided) {
        //? if >=26 {
        price(mob, avoided, net.minecraft.world.level.pathfinder.PathType.FIRE,
            net.minecraft.world.level.pathfinder.PathType.FIRE_IN_NEIGHBOR,
            net.minecraft.world.level.pathfinder.PathType.DAMAGING,
            net.minecraft.world.level.pathfinder.PathType.DAMAGING_IN_NEIGHBOR);
        //?} else if >=1.21 {
        /*price(mob, avoided, net.minecraft.world.level.pathfinder.PathType.DAMAGE_FIRE,
            net.minecraft.world.level.pathfinder.PathType.DANGER_FIRE,
            net.minecraft.world.level.pathfinder.PathType.DAMAGE_OTHER,
            net.minecraft.world.level.pathfinder.PathType.DANGER_OTHER);
        *///?} else {
        /*price(mob, avoided, net.minecraft.world.level.pathfinder.BlockPathTypes.DAMAGE_FIRE,
            net.minecraft.world.level.pathfinder.BlockPathTypes.DANGER_FIRE,
            net.minecraft.world.level.pathfinder.BlockPathTypes.DAMAGE_OTHER,
            net.minecraft.world.level.pathfinder.BlockPathTypes.DANGER_OTHER);
        *///?}
    }

    /** Whether standing at a place hurts: in or over fire, lava or a block that hurts, or beside one. */
    public static boolean hurtsAt(net.minecraft.world.entity.Mob mob, net.minecraft.core.BlockPos at) {
        //? if >=26 {
        return switch (net.minecraft.world.level.pathfinder.WalkNodeEvaluator.getPathTypeStatic(mob, at)) {
            case FIRE, FIRE_IN_NEIGHBOR, DAMAGING, DAMAGING_IN_NEIGHBOR, LAVA -> true;
            default -> false;
        };
        //?} else {
        /*return switch (net.minecraft.world.level.pathfinder.WalkNodeEvaluator.getPathTypeStatic(mob, at)) {
            case DAMAGE_FIRE, DANGER_FIRE, DAMAGE_OTHER, DANGER_OTHER, LAVA -> true;
            default -> false;
        };
        *///?}
    }

    /** Prices lava at what Java charges for it, which is refusing it, or at nothing. */
    public static void priceLava(net.minecraft.world.entity.Mob mob, boolean avoided) {
        //? if >=1.21 {
        price(mob, avoided, net.minecraft.world.level.pathfinder.PathType.LAVA);
        //?} else {
        /*price(mob, avoided, net.minecraft.world.level.pathfinder.BlockPathTypes.LAVA);
        *///?}
    }

    //? if >=1.21 {
    private static void price(net.minecraft.world.entity.Mob mob, boolean avoided,
        net.minecraft.world.level.pathfinder.PathType... kinds) {
        for (net.minecraft.world.level.pathfinder.PathType kind : kinds) {
            mob.setPathfindingMalus(kind, avoided ? kind.getMalus() : 0f);
        }
    }
    //?} else {
    /*private static void price(net.minecraft.world.entity.Mob mob, boolean avoided,
        net.minecraft.world.level.pathfinder.BlockPathTypes... kinds) {
        for (net.minecraft.world.level.pathfinder.BlockPathTypes kind : kinds) {
            mob.setPathfindingMalus(kind, avoided ? kind.getMalus() : 0f);
        }
    }
    *///?}

    /** What a block that hurts costs the mob's pathfinder, a cactus or a berry bush among them. */
    public static float damagingMalus(net.minecraft.world.entity.Mob mob) {
        //? if >=26 {
        return mob.getPathfindingMalus(net.minecraft.world.level.pathfinder.PathType.DAMAGING);
        //?} else if >=1.21 {
        /*return mob.getPathfindingMalus(net.minecraft.world.level.pathfinder.PathType.DAMAGE_OTHER);
        *///?} else {
        /*return mob.getPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.DAMAGE_OTHER);
        *///?}
    }

    /** What lava costs the mob's pathfinder, which is below nothing while it may not go there. */
    public static float lavaMalus(net.minecraft.world.entity.Mob mob) {
        //? if >=1.21 {
        return mob.getPathfindingMalus(net.minecraft.world.level.pathfinder.PathType.LAVA);
        //?} else {
        /*return mob.getPathfindingMalus(net.minecraft.world.level.pathfinder.BlockPathTypes.LAVA);
        *///?}
    }

    /** Whether the mob is already held to somewhere, so a place it was given is not moved. */
    public static boolean hasHome(net.minecraft.world.entity.Mob mob) {
        //? if >=26 {
        return mob.hasHome();
        //?} else {
        /*return mob.hasRestriction();
        *///?}
    }

    /** Whether a place lies where the mob is kept, which is anywhere for a mob kept nowhere. */
    public static boolean withinHome(net.minecraft.world.entity.PathfinderMob mob, net.minecraft.core.BlockPos at) {
        //? if >=26 {
        return mob.isWithinHome(at);
        //?} else {
        /*return mob.isWithinRestriction(at);
        *///?}
    }

    /** Lets the mob wander again, which is what taking the component away amounts to. */
    public static void clearHome(net.minecraft.world.entity.Mob mob) {
        //? if >=26 {
        mob.clearHome();
        //?} else {
        /*mob.clearRestriction();
        *///?}
    }

    /**
     * Multiplies how fast a mob moves, or puts it back when the multiplier is one.
     *
     * A modifier rather than a new base value, so whatever else changed the speed keeps its say.
     * 1.21 took the string name off a modifier and gave it a registry id instead.
     */
    public static void scaleSpeed(net.minecraft.world.entity.Mob mob, double multiplier) {
        net.minecraft.world.entity.ai.attributes.AttributeInstance speed =
            mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        if (speed == null) return;

        //? if >=1.21 {
        Identifier id = Platform.id("mcaddon", "boost");
        speed.removeModifier(id);
        if (multiplier != 1) {
            speed.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                id, multiplier - 1,
                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        }
        //?} else {
        /*java.util.UUID id = java.util.UUID.fromString("7f3d1c90-2d9a-4a1e-9a1f-0b5f2c8d6e41");
        speed.removeModifier(id);
        if (multiplier != 1) {
            speed.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                id, "mcaddon boost", multiplier - 1,
                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_BASE));
        }
        *///?}
    }

    /**
     * Adds `amount` to the entity's movement speed while it drinks, as Java's witch slows while
     * drinking, and takes it off again at nothing.
     */
    public static void drinkingSlowdown(net.minecraft.world.entity.Mob mob, double amount) {
        net.minecraft.world.entity.ai.attributes.AttributeInstance speed =
            mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        if (speed == null) return;

        //? if >=1.21 {
        Identifier id = Platform.id("mcaddon", "drinking");
        speed.removeModifier(id);
        if (amount != 0) {
            speed.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                id, amount, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
        }
        //?} else {
        /*java.util.UUID id = java.util.UUID.fromString("3b0c8f7e-5a41-4d6b-9e2f-6c1d8a7b4f20");
        speed.removeModifier(id);
        if (amount != 0) {
            speed.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                id, "mcaddon drinking", amount,
                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION));
        }
        *///?}
    }

    /** A potion in its bottle, as an entity holds one to drink it. */
    public static net.minecraft.world.item.ItemStack potionStack(net.minecraft.world.item.alchemy.Potion potion) {
        //? if >=1.21 {
        return net.minecraft.world.item.alchemy.PotionContents.createItemStack(net.minecraft.world.item.Items.POTION,
            net.minecraft.core.registries.BuiltInRegistries.POTION.wrapAsHolder(potion));
        //?} else {
        /*return net.minecraft.world.item.alchemy.PotionUtils.setPotion(
            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.POTION), potion);
        *///?}
    }

    public static boolean offersFlower(net.minecraft.world.entity.Entity golem) {
        if (golem instanceof at.ioexception.mcaddon.entity.AddonEntity addon) return addon.offersFlower();

        //? if >=26 {
        return golem instanceof net.minecraft.world.entity.animal.golem.IronGolem holding
            && holding.getOfferFlowerTick() > 0;
        //?} else {
        /*return golem instanceof net.minecraft.world.entity.animal.IronGolem holding
            && holding.getOfferFlowerTick() > 0;
        *///?}
    }

    /**
     * Holds a flower out from a golem, or takes it back off the golem, which ends the offer. An
     * add-on entity's offer is started by its own goal, so only taking it back reaches one.
     */
    public static void offerFlower(net.minecraft.world.entity.Entity golem, boolean offering) {
        if (golem instanceof at.ioexception.mcaddon.entity.AddonEntity addon) {
            if (!offering) addon.holdOutFlower(0);
            return;
        }
        //? if >=26 {
        if (golem instanceof net.minecraft.world.entity.animal.golem.IronGolem holding) {
            holding.offerFlower(offering);
        }
        //?} else {
        /*if (golem instanceof net.minecraft.world.entity.animal.IronGolem holding) {
            holding.offerFlower(offering);
        }
        *///?}
    }

    /** Lets go of whatever is leashed to a mob. What the call takes changed in 1.21.2. */
    public static void dropLeash(net.minecraft.world.entity.Mob mob) {
        //? if >=1.21.2 {
        mob.dropLeash();
        //?} else {
        /*mob.dropLeash(true, true);
        *///?}
    }

    /**
     * Which switch in `minecraft:game_event_movement_tracking` decides whether this event is raised.
     *
     * Null for every other event, which the component says nothing about. The game event itself
     * became a holder in 1.21, which is the whole difference between the two forms.
     */
    //? if >=1.21 {
    public static String movementEvent(
        net.minecraft.core.Holder<net.minecraft.world.level.gameevent.GameEvent> event) {
        net.minecraft.world.level.gameevent.GameEvent raised = event.value();
        if (raised == net.minecraft.world.level.gameevent.GameEvent.STEP.value()) return "emit_move";
        if (raised == net.minecraft.world.level.gameevent.GameEvent.SWIM.value()) return "emit_swim";
        return raised == net.minecraft.world.level.gameevent.GameEvent.FLAP.value() ? "emit_flap" : null;
    }
    //?} else {
    /*public static String movementEvent(net.minecraft.world.level.gameevent.GameEvent event) {
        if (event == net.minecraft.world.level.gameevent.GameEvent.STEP) return "emit_move";
        if (event == net.minecraft.world.level.gameevent.GameEvent.SWIM) return "emit_swim";
        return event == net.minecraft.world.level.gameevent.GameEvent.FLAP ? "emit_flap" : null;
    }
    *///?}

    /** Whether the projectile is a thrown splash water bottle, which older versions never ask. */
    public static boolean isSplashWater(Entity projectile) {
        //? if >=26 {
        return projectile instanceof net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion
            splash && splash.getItem().getOrDefault(net.minecraft.core.component.DataComponents.POTION_CONTENTS,
                net.minecraft.world.item.alchemy.PotionContents.EMPTY)
                .is(net.minecraft.world.item.alchemy.Potions.WATER);
        //?} else {
        /*return false;
        *///?}
    }

    /** Who a tamed animal belongs to. What it stores became an entity reference in 26. */
    public static UUID ownerOf(net.minecraft.world.entity.TamableAnimal animal) {
        //? if >=26 {
        return animal.getOwnerReference() == null ? null : animal.getOwnerReference().getUUID();
        //?} else {
        /*return animal.getOwnerUUID();
        *///?}
    }

    /**
     * Who tamed an entity Java lets a player own, a horse as much as a wolf, or null. Before 26 the
     * horses keep their owner under a spelling of their own, so only the tamable animals answer.
     */
    public static UUID ownerOf(Entity entity) {
        //? if >=26 {
        if (entity instanceof net.minecraft.world.entity.TamableAnimal animal && !animal.isTame()) return null;
        return entity instanceof net.minecraft.world.entity.OwnableEntity ownable
            && ownable.getOwnerReference() != null ? ownable.getOwnerReference().getUUID() : null;
        //?} else {
        /*return entity instanceof net.minecraft.world.entity.TamableAnimal animal && animal.isTame()
            ? animal.getOwnerUUID() : null;
        *///?}
    }

    /**
     * Whether a creaking still has the heart that put it there, and null where the game has neither.
     *
     * The creaking and its heart arrived in 1.21.4, so the two older versions have no entity this
     * can be asked about and a pack asking is told the answer is not available rather than no.
     */
    public static Boolean boundToCreakingHeart(Entity entity) {
        //? if >=1.21.4 {
        return entity instanceof net.minecraft.world.entity.monster.creaking.Creaking creaking
            ? creaking.isHeartBound() : null;
        //?} else {
        /*return null;
        *///?}
    }

    /** Where a mob is kept near, or null when it is kept nowhere. A restriction until 26. */
    public static net.minecraft.core.BlockPos homeOf(net.minecraft.world.entity.Mob mob) {
        //? if >=26 {
        return mob.hasHome() ? mob.getHomePosition() : null;
        //?} else {
        /*return mob.hasRestriction() ? mob.getRestrictCenter() : null;
        *///?}
    }

    /** A player using what is in their hand on the entity, as a click does. 26 asks where it landed. */
    public static net.minecraft.world.InteractionResult interactOn(net.minecraft.world.entity.player.Player player,
        Entity entity,
        net.minecraft.world.InteractionHand hand) {
        //? if >=26 {
        return player.interactOn(entity, hand, entity.position());
        //?} else {
        /*return player.interactOn(entity, hand);
        *///?}
    }

    /**
     * A blast drawn with gusts rather than smoke where `gust` is set, and heard as `sound`.
     *
     * Java chose a blast's particles and sound itself before 1.21, which is what a blast there gets.
     * From 26 the call also takes the block debris, which the gusts of a wind charge go without.
     */
    public static void explode(ServerLevel level, Entity source,
        net.minecraft.world.level.ExplosionDamageCalculator rules, net.minecraft.world.phys.Vec3 at, float power,
        boolean fire, net.minecraft.world.level.Level.ExplosionInteraction interaction, boolean gust,
        net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent> sound) {
        //? if >=1.21 {
        net.minecraft.core.particles.ParticleOptions small = gust
            ? net.minecraft.core.particles.ParticleTypes.GUST_EMITTER_SMALL
            : net.minecraft.core.particles.ParticleTypes.EXPLOSION;
        net.minecraft.core.particles.ParticleOptions large = gust
            ? net.minecraft.core.particles.ParticleTypes.GUST_EMITTER_LARGE
            : net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER;
        //?}
        //? if >=26 {
        level.explode(source, null, rules, at.x, at.y, at.z, power, fire, interaction, small, large,
            net.minecraft.util.random.WeightedList.of(), sound);
        //?} else if >=1.21 {
        /*level.explode(source, null, rules, at.x, at.y, at.z, power, fire, interaction, small, large, sound);
        *///?} else {
        /*level.explode(source, null, rules, at.x, at.y, at.z, power, fire, interaction);
        *///?}
    }

    /**
     * Spares a player thrown by a blast the fall that follows, until it lands, the way a wind charge
     * spares whoever it throws. Nothing before 1.21 keeps track of a throw.
     */
    public static void spareTheFall(net.minecraft.world.entity.player.Player player) {
        //? if >=26 {
        player.setIgnoreFallDamageFromCurrentImpulse(true, player.position());
        //?} else if >=1.21 {
        /*player.currentImpulseImpactPos = player.position();
        player.setIgnoreFallDamageFromCurrentImpulse(true);
        *///?}
    }

    /** A blast that leaves blocks standing and works the switches among them, which 1.20.1 has not got. */
    public static net.minecraft.world.level.Level.ExplosionInteraction toggling() {
        //? if >=1.21 {
        return net.minecraft.world.level.Level.ExplosionInteraction.TRIGGER;
        //?} else {
        /*return net.minecraft.world.level.Level.ExplosionInteraction.NONE;
        *///?}
    }

    /** A null level clears the spawn point. The setter took a record from 26 and five values before. */
    public static void respawnAt(net.minecraft.server.level.ServerPlayer player, ServerLevel level,
        net.minecraft.core.BlockPos at) {
        //? if >=26 {
        net.minecraft.server.level.ServerPlayer.RespawnConfig config = level == null ? null
            : new net.minecraft.server.level.ServerPlayer.RespawnConfig(
                net.minecraft.world.level.storage.LevelData.RespawnData.of(level.dimension(), at, 0f, 0f),
                false);
        player.setRespawnPosition(config, false);
        //?} else {
        /*player.setRespawnPosition(
            level == null ? net.minecraft.world.level.Level.OVERWORLD : level.dimension(),
            level == null ? null : at, 0f, false, false);
        *///?}
    }

    /**
     * Scoops a pack's entity into the bucket the player holds, which Java's own fish do the same way.
     * Empty when the player holds no water bucket. The interface moved into `entity` in 26.2.
     */
    public static java.util.Optional<net.minecraft.world.InteractionResult> scoop(
        net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand,
        at.ioexception.mcaddon.entity.AddonEntity entity) {
        //? if >=26.2 {
        return net.minecraft.world.entity.Bucketable.bucketMobPickup(player, hand, entity);
        //?} else {
        /*return net.minecraft.world.entity.animal.Bucketable.bucketMobPickup(player, hand, entity);
        *///?}
    }

    /** What Java keeps of every mob it carries in a bucket: its name, its health and its flags. */
    public static void saveBucketDefaults(net.minecraft.world.entity.Mob mob,
        net.minecraft.world.item.ItemStack bucket) {
        //? if >=26.2 {
        net.minecraft.world.entity.Bucketable.saveDefaultDataToBucketTag(mob, bucket);
        //?} else {
        /*net.minecraft.world.entity.animal.Bucketable.saveDefaultDataToBucketTag(mob, bucket);
        *///?}
    }

    public static void loadBucketDefaults(net.minecraft.world.entity.Mob mob,
        net.minecraft.nbt.CompoundTag kept) {
        //? if >=26.2 {
        net.minecraft.world.entity.Bucketable.loadDefaultDataFromBucketTag(mob, kept);
        //?} else {
        /*net.minecraft.world.entity.animal.Bucketable.loadDefaultDataFromBucketTag(mob, kept);
        *///?}
    }

    /**
     * Writes one text into what a bucket keeps of the mob inside it, which is handed back to the mob
     * as it is let go. From 1.20.5 that is a component of its own; before, the stack's own tag.
     */
    public static void putBucketText(net.minecraft.world.item.ItemStack bucket, String key, String text) {
        //? if >=1.21 {
        net.minecraft.world.item.component.CustomData.update(
            net.minecraft.core.component.DataComponents.BUCKET_ENTITY_DATA, bucket,
            tag -> tag.putString(key, text));
        //?} else {
        /*bucket.getOrCreateTag().putString(key, text);
        *///?}
    }

    /** Null where nothing was written under that key. 26 made a missing key an empty answer. */
    public static String bucketText(net.minecraft.nbt.CompoundTag kept, String key) {
        //? if >=26 {
        return kept.getString(key).orElse(null);
        //?} else {
        /*return kept.contains(key) ? kept.getString(key) : null;
        *///?}
    }

    /** Where the player respawns, or null while they respawn wherever the world says. */
    public static net.minecraft.core.BlockPos respawnPosition(
        net.minecraft.server.level.ServerPlayer player) {
        //? if >=26 {
        net.minecraft.server.level.ServerPlayer.RespawnConfig config = player.getRespawnConfig();
        return config == null ? null : config.respawnData().pos();
        //?} else {
        /*return player.getRespawnPosition();
        *///?}
    }

    /** Whether bone meal would do anything here. 1.21 dropped the flag naming which side is asking. */
    public static boolean canBonemeal(net.minecraft.world.level.block.BonemealableBlock crop,
        ServerLevel level, net.minecraft.core.BlockPos at,
        net.minecraft.world.level.block.state.BlockState state) {
        //? if >=26.3 {
        /*return crop.isValidBonemealTarget(level, at, state,
            net.minecraft.world.level.block.BonemealSource.MOB);
        *///?} elif >=1.21 {
        return crop.isValidBonemealTarget(level, at, state);
        //?} else {
        /*return crop.isValidBonemealTarget(level, at, state, false);
        *///?}
    }

    /**
     * How far a wolf is through shaking the water off, which runs from nothing to two.
     *
     * 26 answers the count itself. The older versions keep the count private and offer only the
     * shade the wolf is drawn at, which is that count and nothing else, so reading the shade
     * backwards gives the count up to the moment it reaches full.
     */
    public static double wolfShakeAngle(Wolf wolf, float partialTick) {
        //? if >=26 {
        return wolf.getShakeAnim(partialTick);
        //?} elif >=1.21 {
        /*return (wolf.getWetShade(partialTick) - 0.75) * 8;
        *///?} else {
        /*return (wolf.getWetShade(partialTick) - 0.5) * 4;
        *///?}
    }

    /**
     * Whether the entity is a lingering effect rather than one that lands and is gone.
     *
     * 26 gave the two kinds of thrown potion a class each. Before that one class carried both, and
     * the item it was thrown as is what tells them apart.
     */
    public static boolean isLingering(Entity entity) {
        if (entity instanceof net.minecraft.world.entity.AreaEffectCloud) return true;

        //? if >=26 {
        return entity instanceof net.minecraft.world.entity.projectile.throwableitemprojectile
            .ThrownLingeringPotion;
        //?} else {
        /*return entity instanceof net.minecraft.world.entity.projectile.ThrownPotion potion
            && potion.getItem().is(net.minecraft.world.item.Items.LINGERING_POTION);
        *///?}
    }

    /**
     * How many swings a second the held item allows, before anything acting on whoever holds it.
     *
     * A weapon states its speed as an attribute modifier on the stack, which 1.21 moved from a
     * multimap the item answers with into a component the stack carries.
     */
    public static double baseAttackSpeed(LivingEntity living, net.minecraft.world.item.ItemStack held) {
        double speed = living.getAttributeBaseValue(
            net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED);

        //? if >=1.21 {
        return speed + held.getOrDefault(
                net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS,
                net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY)
            .modifiers().stream()
            .filter(entry -> entry.attribute()
                .equals(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED)
                && entry.slot().test(net.minecraft.world.entity.EquipmentSlot.MAINHAND)
                && entry.modifier().operation()
                    == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE)
            .mapToDouble(entry -> entry.modifier().amount())
            .sum();
        //?} else {
        /*return speed + held
            .getAttributeModifiers(net.minecraft.world.entity.EquipmentSlot.MAINHAND)
            .get(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED).stream()
            .filter(modifier -> modifier.getOperation()
                == net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADDITION)
            .mapToDouble(net.minecraft.world.entity.ai.attributes.AttributeModifier::getAmount)
            .sum();
        *///?}
    }

    /** The colour an effect paints its swirls, which 1.21 reached through a holder. */
    public static int effectColour(MobEffectInstance active) {
        //? if >=1.21 {
        return active.getEffect().value().getColor();
        //?} else {
        /*return active.getEffect().getColor();
        *///?}
    }

    /**
     * How long the cooldown a use puts the item under lasts, in seconds, or nothing while it has none.
     *
     * 26 carries the length on the stack, which is where the game's own items keep theirs. The older
     * versions hold a cooldown while it runs and nowhere say how long it was.
     */
    public static float cooldownSeconds(net.minecraft.world.item.ItemStack stack) {
        //? if >=26 {
        net.minecraft.world.item.component.UseCooldown cooldown =
            stack.get(net.minecraft.core.component.DataComponents.USE_COOLDOWN);
        return cooldown == null ? 0f : cooldown.seconds();
        //?} else {
        /*return 0f;
        *///?}
    }

    /** Grows a crop the way a mob's bone meal does. 26.3 names who is applying it. */
    public static void bonemeal(net.minecraft.world.level.block.BonemealableBlock crop, ServerLevel level,
        net.minecraft.util.RandomSource random, net.minecraft.core.BlockPos at,
        net.minecraft.world.level.block.state.BlockState state) {
        //? if >=26.3 {
        /*crop.performBonemeal(level, random, at, state, net.minecraft.world.level.block.BonemealSource.MOB);
        *///?} else {
        crop.performBonemeal(level, random, at, state);
        //?}
    }

    /** Sends an entity's new velocity to its watchers on the next tick, which a push set from outside needs. */
    public static void syncVelocity(Entity entity) {
        //? if >=26.3 {
        /*entity.syncVelocity = true;
        *///?} else {
        entity.hurtMarked = true;
        //?}
    }

    /**
     * The ticks left in which an entity shrugs off another blow. From 26.3 a living entity counts
     * these in a damage cooldown of its own, and the entity's invulnerable time is a separate guard.
     */
    public static int invulnerableTime(Entity entity) {
        //? if >=26.3 {
        /*return entity instanceof LivingEntity living ? living.damageCooldownTime : entity.getInvulnerableTime();
        *///?} else {
        return entity.invulnerableTime;
        //?}
    }

    public static void setInvulnerableTime(Entity entity, int ticks) {
        //? if >=26.3 {
        /*if (entity instanceof LivingEntity living) living.damageCooldownTime = ticks;
        else entity.setInvulnerableTime(ticks);
        *///?} else {
        entity.invulnerableTime = ticks;
        //?}
    }

    /**
     * Swings an entity's arm and shows the swing to whoever watches it.
     *
     * From 26.3 a swing carries the animation of the item in that hand, the attack one for a blow and
     * the interaction one otherwise.
     */
    public static void swing(LivingEntity entity, net.minecraft.world.InteractionHand hand, boolean attack) {
        //? if >=26.3 {
        /*net.minecraft.world.item.ItemStack held = entity.getItemInHand(hand);
        entity.swing(hand, attack ? held.getAttackAnimation() : held.getInteractAnimation(), false);
        *///?} else {
        entity.swing(hand);
        //?}
    }

    public static boolean isSwinging(LivingEntity entity) {
        //? if >=26.3 {
        /*return entity.isSwinging();
        *///?} else {
        return entity.swinging;
        //?}
    }
}
