package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.TargetSelection;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsTargetGoal;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.ai.goal.RestrictSunGoal;
import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

import static java.util.Map.entry;

/**
 * The goal each behaviour a pack may declare becomes, built from that declaration's own body.
 *
 * A behaviour neither table names may still be one the entity carries out on its own clock rather
 * than through a goal, which `AddonEntities.implemented` decides.
 */
final class GoalFactories {
    /** Builds the goal one declaration asks for, or null where it asks for none. */
    @FunctionalInterface
    interface GoalFactory {
        Goal build(AddonEntity entity, JsonObject body, String group);
    }

    static final Map<String, GoalFactory> GOALS = Map.ofEntries(
        entry("minecraft:behavior.float", fromBody(StayAfloatGoal::new)),
        entry("minecraft:behavior.panic", fromBody(PanickingGoal::new)),
        entry("minecraft:behavior.swell", fromBody(SwellGoal::new)),
        entry("minecraft:behavior.beg", fromBody(BegGoal::new)),
        // One squid moves five ways, and Bedrock names each of them separately.
        entry("minecraft:behavior.squid_idle", fromEntity(SquidGoal::idling)),
        entry("minecraft:behavior.squid_dive", fromEntity(SquidGoal::diving)),
        entry("minecraft:behavior.squid_flee", fromEntity(SquidGoal::fleeing)),
        entry("minecraft:behavior.squid_move_away_from_ground", fromEntity(SquidGoal::leavingGround)),
        entry("minecraft:behavior.squid_out_of_water", fromEntity(SquidGoal::flopping)),
        // A slime turns, hops, floats and closes on a target, and Bedrock names each of the
        // four separately.
        entry("minecraft:behavior.slime_random_direction", fromBody(SlimeGoal::turning)),
        entry("minecraft:behavior.slime_keep_on_jumping", fromBody(SlimeGoal::hopping)),
        entry("minecraft:behavior.slime_float", fromBody(SlimeGoal::floating)),
        entry("minecraft:behavior.slime_attack", fromBody(SlimeGoal::attacking)),
        entry("minecraft:behavior.random_stroll", fromBody(StrollGoal::walking)),
        entry("minecraft:behavior.move_outdoors", fromBody(ShelterGoal::outdoors)),
        entry("minecraft:behavior.move_indoors", fromBody(ShelterGoal::indoors)),
        entry("minecraft:behavior.explore_outskirts", fromBody(ExploreOutskirtsGoal::new)),
        entry("minecraft:behavior.look_at_player", fromBody(LookGoal::atPlayers)),
        entry("minecraft:behavior.look_at_trading_player", fromBody(LookGoal::atTradingPlayer)),
        entry("minecraft:behavior.random_look_around", fromBody(LookAroundGoal::new)),
        entry("minecraft:behavior.random_look_around_and_sit", fromBody(LookAroundAndSitGoal::new)),
        entry("minecraft:behavior.look_at_entity", fromBody(LookGoal::atEntities)),
        // Bedrock names the kind of wandering; Java has one stroll goal and a speed.
        entry("minecraft:behavior.move_towards_dwelling_restriction", fromBody((entity, body) ->
            new MoveTowardsRestrictionGoal(entity, Json.number(body, "speed_multiplier", 1)))),
        entry("minecraft:behavior.move_towards_home_restriction", fromBody((entity, body) ->
            new MoveTowardsRestrictionGoal(entity, Json.number(body, "speed_multiplier", 1)))),
        entry("minecraft:behavior.move_towards_restriction", fromBody((entity, body) ->
            new MoveTowardsRestrictionGoal(entity, Json.number(body, "speed_multiplier", 1)))),
        entry("minecraft:behavior.go_home", fromBody(GoHomeGoal::new)),
        entry("minecraft:behavior.move_to_village", fromBody(StrollTowardsVillageGoal::intoVillage)),
        entry("minecraft:behavior.move_through_village", fromBody(VillagePatrolGoal::new)),
        entry("minecraft:behavior.mingle", fromBody(MingleGoal::new)),
        entry("minecraft:behavior.sleep", fromBody(SleepGoal::new)),
        entry("minecraft:behavior.drink_milk", fromBody(DrinkMilkGoal::new)),
        entry("minecraft:behavior.drink_potion", fromBody(DrinkPotionGoal::new)),
        // `within_radius` is how near the target has to be for the walk towards it, as Java's
        // golem states the same 32 Mojang's iron golem does.
        entry("minecraft:behavior.move_towards_target", fromBody((entity, body) ->
            new MoveTowardsTargetGoal(entity, Json.number(body, "speed_multiplier", 1),
                (float) Json.number(body, "within_radius", 0)))),
        entry("minecraft:behavior.random_hover", fromBody(StrollGoal::flying)),
        entry("minecraft:behavior.hover", fromBody(StrollGoal::flying)),
        entry("minecraft:behavior.random_fly", fromBody(StrollGoal::flyingAbout)),
        entry("minecraft:behavior.float_wander", fromBody(FloatWanderGoal::new)),
        entry("minecraft:behavior.random_swim", fromBody(StrollGoal::swimming)),
        entry("minecraft:behavior.swim_wander", fromBody(StrollGoal::wandering)),
        entry("minecraft:behavior.move_to_water", fromBody(MoveToMatchingBlockGoal::water)),
        entry("minecraft:behavior.move_to_liquid", fromBody(MoveToMatchingBlockGoal::liquid)),
        entry("minecraft:behavior.swim_up_for_breath", fromBody(BreatheGoal::new)),
        entry("minecraft:behavior.eat_block", fromBody(GrazeGoal::new)),
        entry("minecraft:behavior.flee_sun", fromBody(FindCoverGoal::new)),
        entry("minecraft:behavior.find_cover", fromBody(FindCoverGoal::new)),
        entry("minecraft:behavior.restrict_sun", fromEntity(RestrictSunGoal::new)),
        entry("minecraft:behavior.break_door", (entity, body, group) ->
            new DoorBreakingGoal(entity, entity.beside(group, "minecraft:annotation.break_door"))),
        // The annotation carries the numbers and the behaviour the goal, so one alone is enough
        // and both together are one goal.
        entry("minecraft:annotation.break_door", (entity, body, group) ->
            entity.has(group, "minecraft:behavior.break_door") ? null : new DoorBreakingGoal(entity, body)),
        entry("minecraft:behavior.follow_mob", fromBody(FollowAnyMobGoal::new)),
        entry("minecraft:behavior.leap_at_target", fromBody(LeapGoal::new)),
        entry("minecraft:behavior.stalk_and_pounce_on_target", fromBody(PounceGoal::new)),
        entry("minecraft:behavior.play", fromBody(PlayGoal::new)),
        entry("minecraft:behavior.stroll_towards_village", fromBody(StrollTowardsVillageGoal::new)),
        entry("minecraft:behavior.follow_owner", fromBody(FollowOwnerGoal::new)),
        entry("minecraft:behavior.mount_pathing", fromBody((entity, body) ->
            new MountPathingGoal(entity, body, Json.number(body, "speed_multiplier", 1)))),
        entry("minecraft:behavior.pickup_items", fromBody(PickupItemsGoal::new)),
        entry("minecraft:behavior.avoid_mob_type", fromBody(AvoidMobsGoal::new)),
        entry("minecraft:behavior.hide", fromBody(HideGoal::new)),
        entry("minecraft:behavior.avoid_block", fromBody(AvoidBlockGoal::new)),
        // Each of these three walks to what a memory sensor wrote down rather than to
        // anything the goal itself was given, which is why none of them carries a target.
        entry("minecraft:memory_behavior.follow_target", fromEntity(MemoryGoal::following)),
        entry("minecraft:memory_behavior.flee_threat", fromEntity(MemoryGoal::fleeing)),
        entry("minecraft:memory_behavior.move_to_position", fromEntity(MemoryGoal::movingToPosition)),
        entry("minecraft:memory_behavior.melee_attack", fromBody(MemoryMeleeGoal::new)),
        entry("minecraft:behavior.tempt", fromBody(TemptedGoal::new)),
        entry("minecraft:behavior.float_tempt", fromBody(TemptedGoal::floating)),
        entry("minecraft:behavior.open_door", fromBody((entity, body) ->
            new OpenDoorGoal(entity, Goals.flag(body, "close_door_after", true)))),
        entry("minecraft:annotation.open_door", fromBody((entity, body) ->
            new OpenDoorGoal(entity, Goals.flag(body, "close_door_after", true)))),
        entry("minecraft:behavior.melee_box_attack", fromBody((entity, body) ->
            new MeleeGoal(entity, body, MeleeGoal.Kind.BOX, new MeleeBase(body, false)))),
        entry("minecraft:behavior.melee_attack", fromBody((entity, body) ->
            new MeleeGoal(entity, body, MeleeGoal.Kind.PLAIN, new MeleeBase(body, false)))),
        entry("minecraft:behavior.delayed_attack", fromBody((entity, body) ->
            new MeleeGoal(entity, body, MeleeGoal.Kind.DELAYED, new MeleeBase(body, false)))),
        entry("minecraft:behavior.stomp_attack", fromBody((entity, body) ->
            new MeleeGoal(entity, body, MeleeGoal.Kind.STOMP, new MeleeBase(body, false)))),
        entry("minecraft:behavior.charge_attack", fromBody(VexChargeGoal::new)),
        entry("minecraft:behavior.ranged_attack", fromBody((entity, body) ->
            new RangedGoal(entity, body, Json.number(body, "speed_multiplier", 1)))),
        entry("minecraft:behavior.ocelotattack", fromBody(OcelotGoal::new)),
        entry("minecraft:behavior.follow_parent", fromBody(FollowKinGoal::parent)),
        entry("minecraft:behavior.follow_caravan", fromBody(FollowKinGoal::caravan)),
        entry("minecraft:behavior.follow_target_leader", fromBody(FollowKinGoal::leader)),
        entry("minecraft:behavior.follow_target_captain", fromBody(FollowKinGoal::captain)),
        entry("minecraft:behavior.move_to_block", fromBody(MoveToMatchingBlockGoal::named)),
        entry("minecraft:behavior.move_to_land", fromBody(MoveToMatchingBlockGoal::land)),
        entry("minecraft:behavior.move_to_lava", fromBody(MoveToMatchingBlockGoal::lava)),
        entry("minecraft:behavior.move_to_random_block", fromBody(MoveToRandomBlockGoal::new)),
        entry("minecraft:behavior.equip_item", fromEntity(EquipItemGoal::new)),
        entry("minecraft:behavior.hold_ground", fromBody(HoldGroundGoal::new)),
        entry("minecraft:behavior.look_at_target", fromBody(LookGoal::atTarget)),
        // Java writes door handling as two goals under one base, and opening is the half
        // Bedrock's own door interaction does.
        entry("minecraft:behavior.door_interact", fromBody((entity, body) -> new OpenDoorGoal(entity, true))),
        entry("minecraft:behavior.raid_garden", fromBody(MoveToMatchingBlockGoal::raid)),
        entry("minecraft:behavior.harvest_farm_block", fromBody(MoveToMatchingBlockGoal::harvest)),
        entry("minecraft:behavior.fertilize_farm_block", fromBody(MoveToMatchingBlockGoal::fertilize)),
        entry("minecraft:behavior.stomp_turtle_egg", fromBody(StompEggGoal::new)),
        entry("minecraft:behavior.timer_flag_1", fromBody((entity, body) ->
            new TimerFlagGoal(entity, body, "timer_flag_1"))),
        entry("minecraft:behavior.timer_flag_2", fromBody((entity, body) ->
            new TimerFlagGoal(entity, body, "timer_flag_2"))),
        entry("minecraft:behavior.timer_flag_3", fromBody((entity, body) ->
            new TimerFlagGoal(entity, body, "timer_flag_3"))),
        entry("minecraft:behavior.random_sitting", fromBody(RestGoal::sitting)),
        entry("minecraft:behavior.lay_down", fromBody(RestGoal::lyingDown)),
        entry("minecraft:behavior.knockback_roar", fromBody(KnockbackRoarGoal::new)),
        entry("minecraft:behavior.eat_carried_item", fromBody(EatCarriedItemGoal::new)),
        entry("minecraft:behavior.move_around_target", fromBody(CircleTargetGoal::new)),
        entry("minecraft:behavior.jump_around_target", fromBody(JumpAroundGoal::new)),
        entry("minecraft:behavior.teleport_to_owner", fromBody(TeleportToOwnerGoal::new)),
        entry("minecraft:behavior.go_and_give_items_to_owner", fromBody(GiveItemsToOwnerGoal::new)),
        entry("minecraft:behavior.pet_sleep_with_owner", fromBody(PetRestGoal::besideSleepingOwner)),
        entry("minecraft:behavior.stay_while_sitting", fromEntity(PetRestGoal::whileSitting)),
        entry("minecraft:behavior.find_mount", fromBody(FindMountGoal::new)),
        entry("minecraft:behavior.roar", fromBody(PoseHoldGoal::roaring)),
        entry("minecraft:behavior.croak", fromBody(PoseHoldGoal::croaking)),
        entry("minecraft:behavior.sniff", fromBody(PoseHoldGoal::sniffing)),
        entry("minecraft:behavior.emerge", fromBody(PoseHoldGoal::emerging)),
        entry("minecraft:behavior.dig", fromBody(PoseHoldGoal::digging)),
        entry("minecraft:behavior.random_search_and_dig", fromBody(SearchAndDigGoal::new)),
        // What a Bedrock dolphin does that nothing else does.
        entry("minecraft:behavior.random_breach", fromBody(DolphinGoal::breaching)),
        entry("minecraft:behavior.find_underwater_treasure", fromBody(DolphinGoal::seekingTreasure)),
        entry("minecraft:behavior.swim_with_entity", fromBody(SwimWithEntityGoal::new)),
        entry("minecraft:behavior.play_dead", fromBody(PlayDeadGoal::new)),
        entry("minecraft:behavior.scared", fromBody(ScaredGoal::new)),
        entry("minecraft:behavior.take_flower", fromBody(TakeFlowerGoal::new)),
        entry("minecraft:behavior.celebrate", fromBody(CelebrateGoal::winning)),
        entry("minecraft:behavior.celebrate_survive", fromBody(CelebrateGoal::surviving)),
        entry("minecraft:behavior.sneeze", fromBody(SneezeGoal::new)),
        entry("minecraft:behavior.roll", fromBody(RollGoal::new)),
        entry("minecraft:behavior.swim_idle", fromBody(SwimIdleGoal::new)),
        entry("minecraft:behavior.restrict_open_door", fromEntity(RestrictOpenDoorGoal::new)),
        entry("minecraft:behavior.rise_to_liquid_level", fromBody(RiseToLiquidLevelGoal::new)),
        entry("minecraft:behavior.move_to_poi", fromBody(MoveToPoiGoal::new)),
        entry("minecraft:behavior.jump_to_block", fromBody(JumpToBlockGoal::new)),
        entry("minecraft:behavior.lay_egg", fromBody(LayEggGoal::new)),
        entry("minecraft:behavior.eat_mob", fromBody(EatMobGoal::new)),
        entry("minecraft:behavior.fire_at_target", fromBody(FireAtTargetGoal::new)),
        entry("minecraft:behavior.charge_held_item", fromBody(ChargeHeldItemGoal::new)),
        entry("minecraft:behavior.circle_around_anchor", fromBody(CircleAroundAnchorGoal::new)),
        entry("minecraft:behavior.controlled_by_player", fromBody(ControlledByPlayerGoal::new)),
        entry("minecraft:behavior.take_block", fromBody(CarryBlockGoal::taking)),
        entry("minecraft:behavior.place_block", fromBody(CarryBlockGoal::placing)),
        entry("minecraft:behavior.enderman_take_block", fromBody(CarryBlockGoal::endermanTaking)),
        entry("minecraft:behavior.enderman_leave_block", fromBody(CarryBlockGoal::endermanLeaving)),
        entry("minecraft:behavior.ram_attack", fromBody(ChargeAttackGoal::ramming)),
        entry("minecraft:behavior.swoop_attack", fromBody(ChargeAttackGoal::swooping)),
        entry("minecraft:behavior.aquatic_charge_attack", fromBody(ChargeAttackGoal::chargingUnderwater)),
        entry("minecraft:behavior.breed", fromBody(BreedGoal::new)),
        entry("minecraft:behavior.trade_with_player", fromBody(TradeGoal::whileTrading)),
        entry("minecraft:behavior.trade_interest", fromBody(TradeGoal::showingWares)),
        // A villager's working life: the shift at a station, the handing round of what was
        // gathered, and the pair of behaviours that make another villager.
        entry("minecraft:behavior.work", fromBody(WorkGoal::working)),
        entry("minecraft:behavior.work_composter", fromBody(WorkGoal::composting)),
        entry("minecraft:behavior.share_items", fromBody(ShareItemsGoal::new)),
        entry("minecraft:behavior.transport_items", fromBody(TransportItemsGoal::new)),
        entry("minecraft:behavior.drop_item_for", fromBody(DropItemForGoal::new)),
        entry("minecraft:behavior.offer_flower", fromBody(OfferFlowerGoal::new)),
        entry("minecraft:behavior.inspect_bookshelf", fromBody(MoveToMatchingBlockGoal::bookshelf)),
        // Bedrock's villager courtship is its own pair of behaviours; what they come to is
        // the same walk towards a willing partner that every other pack animal does.
        entry("minecraft:behavior.make_love", fromBody(BreedGoal::new)),
        entry("minecraft:behavior.receive_love", fromBody(BreedGoal::new)),
        entry("minecraft:behavior.nap", fromBody(NapGoal::new)),
        entry("minecraft:behavior.snacking", fromBody(SnackGoal::new)),
        entry("minecraft:behavior.admire_item", fromBody(BarterGoal::admiring)),
        entry("minecraft:behavior.barter", fromBody(BarterGoal::bartering)),
        // A wind-up held at range: a guardian's beam and a warden's boom.
        entry("minecraft:behavior.guardian_attack", fromBody(BeamAttackGoal::beam)),
        entry("minecraft:behavior.sonic_boom", fromBody(BeamAttackGoal::sonicBoom)),
        entry("minecraft:behavior.investigate_suspicious_location", fromBody(InvestigateGoal::new)),
        entry("minecraft:behavior.silverfish_merge_with_stone", fromEntity(SilverfishGoal::merging)),
        entry("minecraft:behavior.silverfish_wake_up_friends", fromEntity(SilverfishGoal::wakingFriends)),
        entry("minecraft:behavior.vex_random_move", fromEntity(VexMoveGoal::new)),
        entry("minecraft:behavior.wither_random_attack_pos_goal", fromBody(WitherGoal::loosingShots)),
        entry("minecraft:behavior.player_ride_tamed", fromBody(PlayerRideGoal::new)),
        entry("minecraft:behavior.run_around_like_crazy", fromBody(BuckRiderGoal::new)),
        entry("minecraft:behavior.ocelot_sit_on_block", fromBody(MoveToMatchingBlockGoal::sitOnBlock)),
        entry("minecraft:behavior.skeleton_horse_trap", fromBody(HorseTrapGoal::new)),
        entry("minecraft:behavior.use_kinetic_weapon", fromBody((entity, body) ->
            new KineticWeaponGoal(entity, body, new MeleeBase(body, true)))),
        entry("minecraft:behavior.stay_near_noteblock", fromBody(NoteblockGoal::stayingNear)),
        entry("minecraft:behavior.go_and_give_items_to_noteblock", fromBody(NoteblockGoal::deliveringItems)),
        // A dragon's flight and its three attacks, anchored on the place the entity is kept
        // near rather than on the podium Java writes each of these phases around.
        entry("minecraft:behavior.dragonholdingpattern", fromEntity(DragonFlightGoal::circling)),
        entry("minecraft:behavior.dragontakeoff", fromEntity(DragonFlightGoal::takingOff)),
        entry("minecraft:behavior.dragonlanding", fromEntity(DragonFlightGoal::landing)),
        entry("minecraft:behavior.dragonscanning", fromEntity(DragonFlightGoal::scanning)),
        entry("minecraft:behavior.dragonchargeplayer", fromBody(DragonAttackGoal::charging)),
        entry("minecraft:behavior.dragonstrafeplayer", fromBody(DragonAttackGoal::strafing)),
        entry("minecraft:behavior.dragonflaming", fromBody(DragonAttackGoal::flaming)),
        entry("minecraft:behavior.send_event", fromBody(SpellGoal::sendingEvents)),
        entry("minecraft:behavior.summon_entity", fromBody(SpellGoal::summoning))
    );

    static final Map<String, GoalFactory> TARGETS = Map.ofEntries(
        entry("minecraft:behavior.nearest_attackable_target", fromBody((entity, body) -> new HuntGoal(entity, body,
            TargetSelection.from(body, Player.class, Json.number(body, "within_radius", 0))))),
        entry("minecraft:behavior.nearest_prioritized_attackable_target", fromBody((entity, body) ->
            new HuntGoal(entity, body,
                TargetSelection.from(body, Player.class, Json.number(body, "within_radius", 0))))),
        entry("minecraft:behavior.hurt_by_target", fromBody((entity, body) ->
            new RetaliateGoal(entity, body, TargetSelection.from(body, LivingEntity.class, 0)))),
        entry("minecraft:behavior.target_when_pushed", fromBody((entity, body) ->
            new PushedTargetGoal(entity, body, TargetSelection.from(body, LivingEntity.class, 0)))),
        // What the entity does because it belongs to somebody. Each of these reads back the
        // owner that taming stored, so an untamed entity carrying one simply never starts it.
        entry("minecraft:behavior.owner_hurt_target", fromBody(OwnerTargetGoal::whatTheOwnerHurt)),
        entry("minecraft:behavior.owner_hurt_by_target", fromBody(OwnerTargetGoal::whoHurtTheOwner)),
        entry("minecraft:behavior.defend_trusted_target", fromBody(OwnerTargetGoal::defendingTheOwner)),
        entry("minecraft:behavior.vex_copy_owner_target", fromBody(OwnerTargetGoal::whatTheOwnerIsAfter)),
        entry("minecraft:behavior.wither_target_highest_damage", fromBody(WitherGoal::answeringTheWorstAttacker)),
        entry("minecraft:behavior.defend_village_target", fromBody(DefendVillageGoal::new))
    );

    private GoalFactories() {
    }

    private static GoalFactory fromBody(BiFunction<AddonEntity, JsonObject, ? extends Goal> make) {
        return (entity, body, group) -> make.apply(entity, body);
    }

    private static GoalFactory fromEntity(Function<AddonEntity, ? extends Goal> make) {
        return (entity, body, group) -> make.apply(entity);
    }
}
