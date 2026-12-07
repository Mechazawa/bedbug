package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerHooks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;

import java.util.List;

/**
 * What a pack asks of an entity's death, its despawning and its being hurt, which `tp:revenant`
 * carries one group each of.
 */
public final class RevenantGameTests {
    private static final String REVENANT = "tp:revenant";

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
        helper.runAfterDelay(2, () -> Platform.hurt(revenant, level, revenant.damageSources().playerAttack(player), 1f));
        helper.runAfterDelay(2 + PAST_COOLDOWN, () -> {
            assertSeen(helper, revenant, false, false);
            Platform.hurt(revenant, level, revenant.damageSources().magic(), 1f);
        });
        helper.runAfterDelay(2 + 2 * PAST_COOLDOWN, () -> {
            assertSeen(helper, revenant, false, false);
            player.addTag("tp_marked");
            Platform.hurt(revenant, level, revenant.damageSources().playerAttack(player), 1f);
        });
        helper.runAfterDelay(2 + 3 * PAST_COOLDOWN, () -> {
            assertSeen(helper, revenant, false, true);
            Platform.hurt(revenant, level, revenant.damageSources().fall(), 1f);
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
        List.of(ada, bob, cy).forEach(dying -> Platform.kill(dying, helper.getLevel()));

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
        Platform.placeAt(watcher, keeping.getX(), keeping.getY() - WATCHER_BELOW, keeping.getZ(), 0f, 0f);
        ChunkPos chunk = keeping.chunkPosition();

        helper.runAfterDelay(20, () -> {
            helper.assertTrue(wandering.isRemoved(),
                REVENANT + " despawning past 128 blocks stays with its nearest player 150 away.");
            helper.assertFalse(watched.isRemoved(),
                REVENANT + " despawning past 200 blocks went with its nearest player 150 away.");
            helper.assertFalse(keeping.isRemoved(), REVENANT + " that never despawns went.");
            helper.assertTrue(Platform.HELD.holds(helper.getLevel(), chunk),
                REVENANT + " ticking the world holds no chunk.");
            keeping.discard();
            watched.discard();
        });
        helper.runAfterDelay(22, () -> {
            helper.assertFalse(Platform.HELD.holds(helper.getLevel(), chunk),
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
        Platform.leashTo(led, parent);
        Platform.leashTo(left, alone);
        EntityEvents.trigger(parent, "tp:revenant_make_gone_with_children", null, ServerHooks.state());
        EntityEvents.trigger(alone, "tp:revenant_make_gone", null, ServerHooks.state());

        helper.runAfterDelay(1, () -> {
            helper.assertTrue(parent.isRemoved() && alone.isRemoved(), REVENANT + " did not despawn.");
            helper.assertTrue(led.isRemoved(), REVENANT + " removing its children left its leashed pig.");
            helper.assertFalse(left.isRemoved(), REVENANT + " not removing its children took its leashed pig.");
            helper.succeed();
        });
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
        Object arrival = ServerHooks.state().property(revenant.getUUID(), "tp:arrival");
        helper.assertTrue(expected.equals(arrival), REVENANT + " arrived " + arrival + " where " + expected + " was due.");
    }

    private static void assertSeen(GameTestHelper helper, AddonEntity revenant, boolean hurt, boolean byPlayer) {
        boolean hurtSeen = Boolean.TRUE.equals(ServerHooks.state().property(revenant.getUUID(), "tp:hurt_seen"));
        boolean playerSeen = Boolean.TRUE.equals(ServerHooks.state().property(revenant.getUUID(), "tp:player_seen"));
        helper.assertTrue(hurtSeen == hurt, REVENANT + " on_hurt ran: " + hurtSeen + ", where " + hurt + " was due.");
        helper.assertTrue(playerSeen == byPlayer,
            REVENANT + " on_hurt_by_player ran: " + playerSeen + ", where " + byPlayer + " was due.");
    }

    private static Mob still(GameTestHelper helper, String kind, BlockPos where) {
        Mob mob = (Mob) Platform.createMob(BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", kind)).orElseThrow(), helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        Platform.placeAt(mob, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        mob.setNoAi(true);
        helper.getLevel().addFreshEntity(mob);
        return mob;
    }

    private static AddonEntity revenant(GameTestHelper helper, String event, BlockPos where) {
        AddonEntity revenant = BehaviourGameTests.spawn(helper, REVENANT, where);
        if (revenant != null && event != null) EntityEvents.trigger(revenant, event, null, ServerHooks.state());
        return revenant;
    }
}
