package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.server.ChunkHold;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerSession;
import at.ioexception.mcaddon.state.AddonState;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * What a pack asks of an entity's death, its despawning and its being hurt, which `tp:revenant`
 * carries one group each of, and the fields of `minecraft:projectile` `tp:quarrel` carries.
 */
public final class RevenantGameTests {
    private static final String REVENANT = "tp:revenant";
    private static final String QUARREL = "tp:quarrel";

    /** Far enough between two damage ticks that the hurt cooldown is over. */
    private static final int PAST_COOLDOWN = 13;

    /** The filters of `minecraft:on_hurt` and `minecraft:on_hurt_by_player` decide whether each event runs. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 80)
    public void anOnHurtEventRunsOnlyWhereItsFiltersHold(GameTestHelper helper) {
        AddonEntity revenant = revenant(helper, "tp:revenant_make_wary", new BlockPos(1, 0, 1));
        if (revenant == null) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        helper.runAfterDelay(2,
            () -> PlatformMobs.hurt(revenant, level, revenant.damageSources().playerAttack(player), 1f));
        helper.runAfterDelay(2 + PAST_COOLDOWN, () -> {
            assertSeen(helper, revenant, false, false);
            PlatformMobs.hurt(revenant, level, revenant.damageSources().magic(), 1f);
        });
        helper.runAfterDelay(2 + 2 * PAST_COOLDOWN, () -> {
            assertSeen(helper, revenant, false, false);
            player.addTag("tp_marked");
            PlatformMobs.hurt(revenant, level, revenant.damageSources().playerAttack(player), 1f);
        });
        helper.runAfterDelay(2 + 3 * PAST_COOLDOWN, () -> {
            assertSeen(helper, revenant, false, true);
            PlatformMobs.hurt(revenant, level, revenant.damageSources().fall(), 1f);
        });
        helper.runAfterDelay(2 + 4 * PAST_COOLDOWN, () -> {
            assertSeen(helper, revenant, true, true);
            helper.succeed();
        });
    }

    /**
     * `minecraft:spawn_on_death` leaves `spawn_amount` and the extra range of `entity_to_spawn`, named
     * after the dead one unless `inherit_parent_name` is false, born or spawned as `spawn_method`
     * says, and nothing where its filters do not hold.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 20)
    public void aDeathLeavesWhatItsSpawnOnDeathNames(GameTestHelper helper) {
        AddonEntity ada = revenant(helper, "tp:revenant_make_fruitful", new BlockPos(1, 0, 1));
        AddonEntity bob = revenant(helper, "tp:revenant_make_barren", new BlockPos(6, 0, 1));
        AddonEntity cy = revenant(helper, "tp:revenant_make_choosy", new BlockPos(1, 0, 6));
        if (ada == null || bob == null || cy == null) {
            helper.succeed();
            return;
        }
        ada.setCustomName(Component.literal("Ada"));
        bob.setCustomName(Component.literal("Bob"));
        cy.setCustomName(Component.literal("Cy"));
        List.of(ada, bob, cy).forEach(dying -> PlatformMobs.kill(dying, helper.getLevel()));

        helper.runAfterDelay(2, () -> {
            List<AddonEntity> adas = left(helper, ada);
            helper.assertTrue(adas.size() == 3, REVENANT + " stating two and one more left " + adas.size());
            adas.forEach(child -> {
                helper.assertTrue(child.hasCustomName() && "Ada".equals(child.getCustomName().getString()),
                    REVENANT + " left a child that did not take its name.");
                assertArrival(helper, child, "born");
            });

            List<AddonEntity> bobs = left(helper, bob);
            helper.assertTrue(bobs.size() == 1, REVENANT + " stating nothing left " + bobs.size() + " of itself");
            helper.assertFalse(bobs.get(0).hasCustomName(), REVENANT + " not inheriting its name passed it on.");
            assertArrival(helper, bobs.get(0), "spawned");

            helper.assertTrue(left(helper, cy).isEmpty(), REVENANT + " whose filters fail left something behind.");
            helper.succeed();
        });
    }

    /** The heights a despawn test works at, far above every other test's players. */
    private static final int HIGH = 200;
    private static final int WATCHER_BELOW = 150;

    /**
     * `minecraft:tick_world` with `never_despawn` off despawns past `distance_to_players`, and lets
     * go of the world it kept awake once it is gone.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void aTickingEntityDespawnsOnlyPastItsDistanceToPlayers(GameTestHelper helper) {
        AddonEntity keeping = aloft(helper, "tp:revenant_make_keeping");
        AddonEntity wandering = aloft(helper, "tp:revenant_make_wandering");
        AddonEntity watched = aloft(helper, "tp:revenant_make_watched");
        if (keeping == null || wandering == null || watched == null) {
            helper.succeed();
            return;
        }
        ServerPlayer watcher = helper.makeMockServerPlayerInLevel();
        watcher.setNoGravity(true);
        PlatformMobs.placeAt(watcher, keeping.getX(), keeping.getY() - WATCHER_BELOW, keeping.getZ(), 0f, 0f);
        ChunkPos chunk = keeping.chunkPosition();

        helper.runAfterDelay(20, () -> {
            helper.assertTrue(wandering.isRemoved(),
                REVENANT + " despawning past 128 blocks stays with its nearest player 150 away.");
            helper.assertFalse(watched.isRemoved(),
                REVENANT + " despawning past 200 blocks went with its nearest player 150 away.");
            helper.assertFalse(keeping.isRemoved(), REVENANT + " that never despawns went.");
            helper.assertTrue(ChunkHold.HELD.holds(helper.getLevel(), chunk),
                REVENANT + " ticking the world holds no chunk.");
            keeping.discard();
            watched.discard();
        });
        helper.runAfterDelay(22, () -> {
            helper.assertFalse(ChunkHold.HELD.holds(helper.getLevel(), chunk),
                REVENANT + " ticking the world still holds its chunk once it is gone.");
            helper.succeed();
        });
    }

    /** `remove_child_entities` takes what is leashed to the entity along with it. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 20)
    public void anInstantDespawnTakesItsLeashedChildrenOnlyWhenAsked(GameTestHelper helper) {
        AddonEntity parent = revenant(helper, null, new BlockPos(1, 0, 1));
        AddonEntity alone = revenant(helper, null, new BlockPos(1, 0, 5));
        if (parent == null || alone == null) {
            helper.succeed();
            return;
        }
        Mob led = still(helper, "pig", new BlockPos(3, 0, 1));
        Mob left = still(helper, "pig", new BlockPos(3, 0, 5));
        PlatformMobs.leashTo(led, parent);
        PlatformMobs.leashTo(left, alone);
        EntityEvents.trigger(parent, "tp:revenant_make_gone_with_children", null);
        EntityEvents.trigger(alone, "tp:revenant_make_gone", null);

        helper.runAfterDelay(1, () -> {
            helper.assertTrue(parent.isRemoved() && alone.isRemoved(), REVENANT + " did not despawn.");
            helper.assertTrue(led.isRemoved(), REVENANT + " removing its children left its leashed pig.");
            helper.assertFalse(left.isRemoved(), REVENANT + " not removing its children took its leashed pig.");
            helper.succeed();
        });
    }

    /** Under `hit_nearest_passenger` a shot at a boat lands on the pig in it. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void aShotAtAVehicleLandsOnItsPassengerWhenAsked(GameTestHelper helper) {
        Mob passenger = boated(helper, new BlockPos(4, 0, 1));
        Mob plain = boated(helper, new BlockPos(4, 0, 5));
        AddonEntity through = shot(helper, "tp:quarrel_make_passenger", new BlockPos(1, 0, 1), EAST);
        AddonEntity onto = shot(helper, null, new BlockPos(1, 0, 5), EAST);
        if (through == null || onto == null) {
            helper.succeed();
            return;
        }

        helper.succeedWhen(() -> {
            helper.assertTrue(through.isRemoved() && onto.isRemoved(), QUARREL + " has not hit yet.");
            helper.assertTrue(passenger.getHealth() < passenger.getMaxHealth(),
                QUARREL + " hitting the nearest passenger left the pig in the boat unhurt.");
            helper.assertTrue(plain.getHealth() == plain.getMaxHealth(),
                QUARREL + " hitting the boat hurt the pig in it.");
        });
    }

    /** Under `hit_water` a shot stops on the surface of water; without it, it flies on through. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void aShotStopsOnWaterWhenItsProjectileHitsWater(GameTestHelper helper) {
        pool(helper, new BlockPos(1, 0, 1));
        pool(helper, new BlockPos(5, 0, 1));
        AddonEntity wet = shot(helper, "tp:quarrel_make_wet", new BlockPos(1, 4, 1), DOWN);
        AddonEntity dry = shot(helper, "tp:quarrel_make_dry", new BlockPos(5, 4, 1), DOWN);
        if (wet == null || dry == null) {
            helper.succeed();
            return;
        }
        double surface = helper.absolutePos(new BlockPos(1, 1, 1)).getY() + 0.5;

        helper.runAfterDelay(15, () -> {
            helper.assertTrue(wet.isAlive() && wet.getY() > surface && wet.getDeltaMovement().lengthSqr() == 0,
                QUARREL + " hitting water is at " + wet.getY() + " moving " + wet.getDeltaMovement());
            helper.assertTrue(dry.isRemoved() || dry.getY() < surface,
                QUARREL + " passing through water stopped at " + dry.getY());
            dry.discard();
            helper.succeed();
        });
    }

    /** Under `lightning` a hit in a thunderstorm calls a bolt down on what it struck. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 60, skyAccess = true, environment = THUNDER)
    public void aShotCallsLightningInAThunderstormWhenAsked(GameTestHelper helper) {
        Mob charged = still(helper, "cow", new BlockPos(4, 0, 1));
        Mob plain = still(helper, "cow", new BlockPos(4, 0, 6));
        AddonEntity bolt = shot(helper, "tp:quarrel_make_charged", new BlockPos(1, 0, 1), EAST);
        AddonEntity dud = shot(helper, null, new BlockPos(1, 0, 6), EAST);
        if (bolt == null || dud == null) {
            helper.succeed();
            return;
        }
        // The environment starts the storm, which otherwise takes five seconds to build.
        helper.getLevel().setRainLevel(1f);
        helper.getLevel().setThunderLevel(1f);
        boolean[] struck = new boolean[2];
        helper.onEachTick(() -> {
            struck[0] |= boltBeside(helper, charged);
            struck[1] |= boltBeside(helper, plain);
        });

        helper.runAfterDelay(30, () -> {
            boolean thundering = helper.getLevel().isThundering();
            // The environment clears the weather as the batch ends, and the levels would take five
            // seconds more to fall, a storm over the next batch.
            helper.getLevel().setRainLevel(0f);
            helper.getLevel().setThunderLevel(0f);
            helper.assertTrue(thundering, "The test environment is not a thunderstorm.");
            helper.assertTrue(struck[0], QUARREL + " channelling lightning called no bolt on the cow it hit.");
            helper.assertFalse(struck[1], QUARREL + " not channelling lightning called a bolt.");
            helper.succeed();
        });
    }

    /** `particle` is shown where the shot hits, by its legacy name. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void aShotShowsItsParticleWhereItHits(GameTestHelper helper) {
        helper.setBlock(new BlockPos(5, 0, 1), Blocks.STONE);
        KeeperGoalGameTests.Listener listener = KeeperGoalGameTests.Listener.join(helper, new BlockPos(3, 1, 3));
        AddonEntity smoky = shot(helper, "tp:quarrel_make_smoky", new BlockPos(1, 0, 1), EAST);
        if (smoky == null) {
            listener.leave();
            helper.succeed();
            return;
        }
        AABB wall = new AABB(helper.absolutePos(new BlockPos(5, 0, 1))).inflate(1);

        helper.succeedWhen(() -> {
            //? if >=26.3 {
            /*boolean shown = listener.particles().stream().anyMatch(packet ->
                packet.particle().getType() == ParticleTypes.LARGE_SMOKE
                    && wall.contains(packet.x(), packet.y(), packet.z()));
            *///?} else {
            boolean shown = listener.particles().stream().anyMatch(packet ->
                packet.getParticle().getType() == ParticleTypes.LARGE_SMOKE
                    && wall.contains(packet.getX(), packet.getY(), packet.getZ()));
            //?}
            helper.assertTrue(shown, QUARREL + " showing largesmoke where it hits showed none at the wall.");
            listener.leave();
        });
    }

    private static final String THUNDER = "mcaddon:gametest/thunder";
    private static final Vec3 EAST = new Vec3(1, 0, 0);
    private static final Vec3 DOWN = new Vec3(0, -1, 0);

    private static boolean boltBeside(GameTestHelper helper, Entity cow) {
        return !helper.getLevel().getEntitiesOfClass(LightningBolt.class, cow.getBoundingBox().inflate(1.5)).isEmpty();
    }

    /** A water column two deep in a stone well, open at the top. */
    private static void pool(GameTestHelper helper, BlockPos at) {
        for (int y = 0; y < 2; y++) {
            for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                helper.setBlock(at.above(y).relative(side), Blocks.STONE);
            }
            helper.setBlock(at.above(y), Blocks.WATER);
        }
    }

    /** A still pig sitting in a boat. */
    private static Mob boated(GameTestHelper helper, BlockPos where) {
        Entity boat = PlatformMobs.createMob(BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", "oak_boat")).orElseThrow(), helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        PlatformMobs.placeAt(boat, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        helper.getLevel().addFreshEntity(boat);
        Mob pig = still(helper, "pig", where);
        PlatformMobs.mount(pig, boat);
        return pig;
    }

    /** A quarrel fired from the middle of a block, a little above its floor, with a group switched on. */
    private static AddonEntity shot(GameTestHelper helper, String event, BlockPos where, Vec3 aim) {
        net.minecraft.world.entity.EntityType<?> type = AddonEntities.typeOf(QUARREL);
        if (type == null) return null;

        Entity shot = PlatformMobs.createMob(type, helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        PlatformMobs.placeAt(shot, at.getX() + 0.5, at.getY() + 0.1, at.getZ() + 0.5, 0f, 0f);
        helper.getLevel().addFreshEntity(shot);
        AddonEntity quarrel = (AddonEntity) shot;
        if (event != null) EntityEvents.trigger(quarrel, event, null);
        quarrel.launchAsProjectile(null, aim);
        return quarrel;
    }

    /** A revenant held still in the air, far over the test. */
    private static AddonEntity aloft(GameTestHelper helper, String event) {
        AddonEntity revenant = revenant(helper, event, new BlockPos(1, HIGH, 1));
        if (revenant != null) revenant.setNoGravity(true);
        return revenant;
    }

    /** The living revenants a dead one left where it fell. */
    private static List<AddonEntity> left(GameTestHelper helper, AddonEntity dead) {
        return helper.getLevel().getEntitiesOfClass(AddonEntity.class, dead.getBoundingBox().inflate(1),
            entity -> entity != dead && entity.isAlive() && entity.getType() == dead.getType());
    }

    private static void assertArrival(GameTestHelper helper, AddonEntity revenant, String expected) {
        Object arrival = ServerSession.stateOf(revenant).property(revenant.getUUID(), "tp:arrival");
        helper.assertTrue(expected.equals(arrival),
            REVENANT + " arrived " + arrival + " where " + expected + " was due.");
    }

    private static void assertSeen(GameTestHelper helper, AddonEntity revenant, boolean hurt, boolean byPlayer) {
        AddonState state = ServerSession.stateOf(revenant);
        boolean hurtSeen = Boolean.TRUE.equals(state.property(revenant.getUUID(), "tp:hurt_seen"));
        boolean playerSeen = Boolean.TRUE.equals(state.property(revenant.getUUID(), "tp:player_seen"));
        helper.assertTrue(hurtSeen == hurt, REVENANT + " on_hurt ran: " + hurtSeen + ", where " + hurt + " was due.");
        helper.assertTrue(playerSeen == byPlayer,
            REVENANT + " on_hurt_by_player ran: " + playerSeen + ", where " + byPlayer + " was due.");
    }

    private static Mob still(GameTestHelper helper, String kind, BlockPos where) {
        Mob mob = (Mob) PlatformMobs.createMob(BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", kind)).orElseThrow(), helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        PlatformMobs.placeAt(mob, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        mob.setNoAi(true);
        helper.getLevel().addFreshEntity(mob);
        return mob;
    }

    private static AddonEntity revenant(GameTestHelper helper, String event, BlockPos where) {
        AddonEntity revenant = BehaviourGameTests.spawn(helper, REVENANT, where);
        if (revenant != null && event != null) EntityEvents.trigger(revenant, event, null);
        return revenant;
    }
}
