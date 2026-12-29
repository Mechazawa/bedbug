package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.behaviour.Descriptor;
import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackSettings;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.platform.PlatformWorldgen;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.registry.AddonFogs;
import at.ioexception.mcaddon.registry.AddonItems;
import at.ioexception.mcaddon.registry.AddonParticles;
import at.ioexception.mcaddon.server.EntityEvents;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
//? if >=26.2 {
import net.minecraft.advancements.triggers.CriteriaTriggers;
//?} else {
/*import net.minecraft.advancements.CriteriaTriggers;
*///?}
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * What an add-on does once it is loaded into a world.
 *
 * These run against the synthetic pack `tools/testpack` builds, which the game test task installs
 * first, so they assert on content this repository owns rather than on anybody else's. With no pack
 * present each one succeeds without asserting, because a checkout is allowed to have no add-on.
 */
public final class PackGameTests {
    /** Inside the 8x8x8 the empty structure covers, clear of its edges. */
    private static final BlockPos STAND = new BlockPos(1, 2, 1);

    /** The entity the synthetic pack declares, which every assertion about one uses. */
    private static final String ENTITY = "tp:ember";

    /** The entity whose components state a value and a ceiling that differ. */
    private static final String HURT_ENTITY = "tp:wisp";
    private static final String BLOCK = "tp:lamp";
    private static final String FOG = "tp:dusk";

    private static final Map<Direction, BooleanProperty> ARMS = Map.of(Direction.NORTH, BlockStateProperties.NORTH,
        Direction.SOUTH, BlockStateProperties.SOUTH, Direction.EAST, BlockStateProperties.EAST,
        Direction.WEST, BlockStateProperties.WEST);
    private static final Map<Direction, EnumProperty<WallSide>> WALL_SIDES = Map.of(
        Direction.NORTH, BlockStateProperties.NORTH_WALL, Direction.SOUTH, BlockStateProperties.SOUTH_WALL,
        Direction.EAST, BlockStateProperties.EAST_WALL, Direction.WEST, BlockStateProperties.WEST_WALL);

    /** The two the pack declares for the components a plain mob has no occasion to use. */
    private static final String PROJECTILE = "tp:spark";
    private static final String SLOW_DYING = "tp:warden";

    /** The pack's own entity texture, whose top band is written with Bedrock's cut-out alpha. */
    private static final String MARKED_TEXTURE = "textures/entity/sprite";

    /** The body colour the pack's highest subpack paints that texture in, and no other form does. */
    private static final int BRIGHT_SPRITE_BODY = 0xEB9620;

    /**
     * A pack's own entity reaches the world and stays there.
     *
     * Registering a type is not the same as being able to spawn one: the attributes, the goals and
     * the components all run when it arrives, and any of them throwing takes the entity with it.
     */
    @GameTest()
    public void aPackEntitySpawnsAndSurvives(GameTestHelper helper) {
        EntityType<?> type = AddonEntities.typeOf(ENTITY);
        if (type == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        Entity spawned = PlatformMobs.createMob(type, level);
        helper.assertTrue(spawned != null, ENTITY + " could not be created.");

        BlockPos at = helper.absolutePos(STAND);
        PlatformMobs.placeAt(spawned, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        helper.assertTrue(level.addFreshEntity(spawned), ENTITY + " was refused by the world.");

        helper.runAfterDelay(5, () -> {
            helper.assertFalse(spawned.isRemoved(), ENTITY + " did not survive five ticks.");
            helper.assertTrue(spawned.isAlive(), ENTITY + " arrived dead.");
            helper.succeed();
        });
    }

    /**
     * An item whose `minecraft:fuel` states a duration lights a furnace and burns away.
     *
     * The fuel list is a registry up to 26.2 and from 26.3 a component naming an entry the
     * converter writes, so either half going missing leaves the furnace cold with the wand in it.
     */
    @GameTest()
    public void aPackItemBurnsInAFurnace(GameTestHelper helper) {
        Item wand = AddonItems.named("tp:wand");
        if (wand == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(STAND);
        level.setBlockAndUpdate(at, net.minecraft.world.level.block.Blocks.FURNACE.defaultBlockState());
        net.minecraft.world.Container furnace = (net.minecraft.world.Container) level.getBlockEntity(at);
        furnace.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.RAW_IRON));
        furnace.setItem(1, new net.minecraft.world.item.ItemStack(wand));

        helper.runAfterDelay(5, () -> {
            helper.assertTrue(level.getBlockState(at).getValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT),
                "A furnace fed tp:wand did not light.");
            helper.assertTrue(furnace.getItem(1).isEmpty(), "A lit furnace did not burn tp:wand.");
            helper.succeed();
        });
    }

    /**
     * The health a pack asked for is the health the entity has.
     *
     * `minecraft:health` becomes an attribute on the type, which is fixed when the type is built, so
     * a component read at the wrong moment silently leaves the entity on the default twenty.
     */
    @GameTest()
    public void aPackEntityCarriesTheHealthItAskedFor(GameTestHelper helper) {
        EntityType<?> type = AddonEntities.typeOf(ENTITY);
        if (type == null) {
            helper.succeed();
            return;
        }

        Entity spawned = PlatformMobs.createMob(type, helper.getLevel());
        helper.assertTrue(spawned instanceof net.minecraft.world.entity.LivingEntity,
            ENTITY + " is not something that can be hurt.");

        net.minecraft.world.entity.LivingEntity living = (net.minecraft.world.entity.LivingEntity) spawned;
        helper.assertTrue(living.getMaxHealth() > 0,
            ENTITY + " has no health at all.");
        helper.assertTrue(living.getHealth() == living.getMaxHealth(),
            ENTITY + " arrived already hurt.");
        helper.succeed();
    }

    /**
     * A pack's projectile flies the arc its own component describes.
     *
     * A mob is not a `Projectile`, so nothing about the arc comes from the game: the velocity, the
     * inertia taken off it each tick and the gravity under it are all read out of
     * `minecraft:projectile`. What this catches is the flight never starting, which leaves the
     * entity hanging where it was put with the goals and the gravity both switched off.
     */
    @GameTest()
    public void aPackProjectileFlies(GameTestHelper helper) {
        EntityType<?> type = AddonEntities.typeOf(PROJECTILE);
        if (type == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        Entity shot = PlatformMobs.createMob(type, level);
        helper.assertTrue(shot instanceof AddonEntity, PROJECTILE + " is not a pack entity.");

        BlockPos at = helper.absolutePos(STAND);
        PlatformMobs.placeAt(shot, at.getX() + 0.5, at.getY() + 3, at.getZ() + 0.5, 0f, 0f);
        helper.assertTrue(level.addFreshEntity(shot), PROJECTILE + " was refused by the world.");

        double from = shot.getZ();
        ((AddonEntity) shot).launchAsProjectile(null, new net.minecraft.world.phys.Vec3(0, 0, 1));
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(shot.getZ() > from,
                PROJECTILE + " did not move along the direction it was fired in.");
            helper.succeed();
        });
    }

    /**
     * A projectile struck in flight under `reflect_on_hurt` turns the way its attacker faces and
     * becomes the attacker's, and one struck inside its `reflect_immunity` does not turn.
     *
     * The spark flies east and the player strikes it facing west; Java would hurt a spark of one
     * health to death either time.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = REFLECT_TICKS)
    public void aProjectileStruckInFlightTurnsTheWayItsAttackerFaces(GameTestHelper helper) {
        AddonEntity early = flyingEast(helper, WEST_EDGE);
        AddonEntity late = flyingEast(helper, WEST_EDGE.south(2));
        if (early == null || late == null) {
            helper.succeed();
            return;
        }

        net.minecraft.world.entity.player.Player batter = Platform.mockPlayer(helper);
        // Above the line both sparks fly along, so neither lands on the batter.
        PlatformMobs.placeAt(batter, late.getX(), late.getY() + 3, late.getZ(), WEST, 0f);
        PlatformMobs.hurt(early, helper.getLevel(), early.damageSources().playerAttack(batter), 1f);
        helper.assertFalse(early.isAlive() && early.getDeltaMovement().x < 0,
            PROJECTILE + " was struck inside its tenth of a second of immunity and turned anyway.");

        helper.runAfterDelay(PAST_IMMUNITY, () -> {
            PlatformMobs.hurt(late, helper.getLevel(), late.damageSources().playerAttack(batter), 1f);
            helper.assertTrue(late.isAlive(), PROJECTILE + " reflects when struck and was hurt to death.");
            helper.assertTrue(late.getDeltaMovement().x < 0,
                PROJECTILE + " was struck by a player facing west and flies " + late.getDeltaMovement() + ".");
            helper.assertTrue(late.firedBy() == batter, PROJECTILE + " was batted back and is not its batter's.");
            helper.succeed();
        });
    }

    /** A projectile struck in flight is removed under `destroy_on_hurt` and stops dead under `stop_on_hurt`. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = REFLECT_TICKS)
    public void aProjectileStruckInFlightGoesOrStopsAsItsGroupSays(GameTestHelper helper) {
        AddonEntity brittle = flyingEast(helper, STAND);
        AddonEntity dull = flyingEast(helper, STAND.south(2));
        if (brittle == null || dull == null) {
            helper.succeed();
            return;
        }

        EntityEvents.trigger(brittle, "tp:make_brittle", null);
        EntityEvents.trigger(dull, "tp:make_dull", null);
        net.minecraft.world.entity.player.Player batter = Platform.mockPlayer(helper);
        PlatformMobs.hurt(brittle, helper.getLevel(), brittle.damageSources().playerAttack(batter), 0.5f);
        PlatformMobs.hurt(dull, helper.getLevel(), dull.damageSources().playerAttack(batter), 0.5f);
        helper.assertTrue(brittle.isRemoved(), PROJECTILE + " is destroyed when struck and flies on.");
        helper.assertTrue(dull.isAlive() && dull.getDeltaMovement().lengthSqr() == 0,
            PROJECTILE + " stops when struck and moves at " + dull.getDeltaMovement() + ".");
        helper.succeed();
    }

    /** Past the tenth of a second the spark cannot be batted back in, and short of the structure's far side. */
    private static final int PAST_IMMUNITY = 4;
    private static final int REFLECT_TICKS = 40;

    private static final BlockPos WEST_EDGE = new BlockPos(0, 2, 1);

    /** The yaw a mob faces west at. */
    private static final float WEST = 90f;

    /** A spark three blocks up, fired east by nobody. */
    private static AddonEntity flyingEast(GameTestHelper helper, BlockPos where) {
        EntityType<?> type = AddonEntities.typeOf(PROJECTILE);
        if (type == null) return null;

        ServerLevel level = helper.getLevel();
        Entity shot = PlatformMobs.createMob(type, level);
        BlockPos at = helper.absolutePos(where);
        PlatformMobs.placeAt(shot, at.getX() + 0.5, at.getY() + 3, at.getZ() + 0.5, 0f, 0f);
        level.addFreshEntity(shot);
        ((AddonEntity) shot).launchAsProjectile(null, new net.minecraft.world.phys.Vec3(1, 0, 0));
        return (AddonEntity) shot;
    }

    /**
     * A projectile that turns `isolated_physics` off is held back by the cobwebs it flies through.
     *
     * The pack's spark turns the flag off, as Mojang's own arrows do, which puts its flight on the
     * path every other entity is moved along. A flight still teleported along its arc crosses the
     * webs at the speed it was fired at.
     */
    @GameTest()
    public void aProjectileOffItsIsolatedPathIsHeldBackByCobwebs(GameTestHelper helper) {
        EntityType<?> type = AddonEntities.typeOf(PROJECTILE);
        if (type == null) {
            helper.succeed();
            return;
        }

        for (int z = STAND.getZ(); z < STAND.getZ() + WEBS; z++) {
            helper.setBlock(new BlockPos(STAND.getX(), STAND.getY(), z),
                net.minecraft.world.level.block.Blocks.COBWEB);
        }
        ServerLevel level = helper.getLevel();
        Entity shot = PlatformMobs.createMob(type, level);
        BlockPos at = helper.absolutePos(STAND);
        PlatformMobs.placeAt(shot, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        helper.assertTrue(level.addFreshEntity(shot), PROJECTILE + " was refused by the world.");

        double from = shot.getZ();
        ((AddonEntity) shot).launchAsProjectile(null, new net.minecraft.world.phys.Vec3(0, 0, 1));
        helper.runAfterDelay(3, () -> {
            double flown = shot.getZ() - from;
            helper.assertTrue(flown > 0, PROJECTILE + " did not move through the webs at all.");
            helper.assertTrue(flown < WEBBED_REACH,
                PROJECTILE + " flew " + flown + " blocks through cobwebs in three ticks.");
            helper.succeed();
        });
    }

    /** The cobwebs laid in the spark's path, and less than three unhindered ticks of its flight. */
    private static final int WEBS = 6;
    private static final double WEBBED_REACH = 3;

    /**
     * `minecraft:custom_hit_test` widens what a hit may land on and leaves the collision box alone.
     *
     * The two are separate components in Bedrock and one question in Java, so the check is that the
     * pick radius grew and the bounding box did not.
     */
    @GameTest()
    public void aPackEntityIsHitOnItsOwnHitboxes(GameTestHelper helper) {
        EntityType<?> type = AddonEntities.typeOf(PROJECTILE);
        if (type == null) {
            helper.succeed();
            return;
        }

        Entity shot = PlatformMobs.createMob(type, helper.getLevel());
        helper.assertTrue(shot.getPickRadius() > 0,
            PROJECTILE + " declares hitboxes wider than its collision box and answers none of them.");
        // The hitbox is one tall and centred half a block up, so its top reaches 0.75 above the
        // quarter block collision box, which is further than the 0.625 its width alone gives.
        helper.assertTrue(shot.getPickRadius() >= 0.75f,
            PROJECTILE + " declares a hitbox one block tall and answers a reach of " + shot.getPickRadius() + ".");
        helper.assertTrue(shot.getBbWidth() < 1,
            PROJECTILE + " widened its collision box, which the component does not describe.");
        helper.succeed();
    }

    /**
     * An entity a pack gave the dragon's death takes the dragon's two hundred ticks to die.
     *
     * A mob ordinarily disappears twenty ticks after its health reaches zero, so the entity is
     * ticked past that and has to still be standing. The ticks are driven here rather than waited
     * for, because a game test has twenty of its own to reach a verdict in.
     */
    @GameTest()
    public void aPackEntityDiesTheLongWay(GameTestHelper helper) {
        EntityType<?> type = AddonEntities.typeOf(SLOW_DYING);
        if (type == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        Entity dying = PlatformMobs.createMob(type, level);
        BlockPos at = helper.absolutePos(STAND);
        PlatformMobs.placeAt(dying, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        helper.assertTrue(level.addFreshEntity(dying), SLOW_DYING + " was refused by the world.");

        net.minecraft.world.entity.LivingEntity living = (net.minecraft.world.entity.LivingEntity) dying;
        living.setHealth(0f);
        for (int i = 0; i < ORDINARY_DEATH_TICKS * 2; i++) {
            living.tick();
        }
        helper.assertFalse(dying.isRemoved(),
            SLOW_DYING + " was gone before a two hundred tick death could finish.");
        helper.assertTrue(living.deathTime > ORDINARY_DEATH_TICKS,
            SLOW_DYING + " counted no further than an ordinary mob's death.");
        helper.succeed();
    }

    /** How long a mob Java has no other plan for lies there before it is taken away. */
    private static final int ORDINARY_DEATH_TICKS = 20;

    /**
     * A pack's entity runs its own events without ending the tick.
     *
     * An event names component groups to add and remove and commands to run, and all of it happens
     * on an entity that is in the world, so a mistake anywhere in it reaches the server thread.
     */
    @GameTest()
    public void aPackEntityRunsItsOwnEvents(GameTestHelper helper) {
        EntityType<?> type = AddonEntities.typeOf(ENTITY);
        if (type == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        Entity spawned = PlatformMobs.createMob(type, level);
        BlockPos at = helper.absolutePos(STAND);
        PlatformMobs.placeAt(spawned, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        level.addFreshEntity(spawned);

        EntityEvents.trigger(spawned, "minecraft:entity_spawned", null);
        EntityEvents.trigger(spawned, "tp:no_such_event", null);

        helper.runAfterDelay(3, () -> {
            helper.assertFalse(spawned.isRemoved(),
                ENTITY + " was lost by running an event on it.");
            helper.succeed();
        });
    }

    /**
     * A pack's entity drops what its loot table holds.
     *
     * Where that table is asked for differs across the four versions this builds against, and a
     * mistake there costs every pack its drops while everything else still works. Nothing short of
     * a real death in a real world exercises it, which is why this is a game test and not a unit one.
     */
    @GameTest()
    public void aPackEntityDropsItsLoot(GameTestHelper helper) {
        EntityType<?> type = AddonEntities.typeOf(ENTITY);
        if (type == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        Entity spawned = PlatformMobs.createMob(type, level);
        helper.assertTrue(spawned instanceof at.ioexception.mcaddon.entity.AddonEntity,
            ENTITY + " is not an add-on entity.");

        BlockPos at = helper.absolutePos(STAND);
        PlatformMobs.placeAt(spawned, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        level.addFreshEntity(spawned);

        // A vanilla table rather than a pack's own: every version ships one, and what is under test
        // is the hook that reaches a table at all, not which table a pack named.
        ((at.ioexception.mcaddon.entity.AddonEntity) spawned)
            .setLootTable(Platform.id("minecraft", "entities/cow"));
        PlatformMobs.kill(spawned, level);

        helper.runAfterDelay(3, () -> {
            helper.assertFalse(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                spawned.getBoundingBox().inflate(4)).isEmpty(),
                ENTITY + " died holding a loot table and dropped nothing.");
            helper.succeed();
        });
    }

    /**
     * A pack's block places and comes back as itself.
     *
     * The conversion writes a block, its states and its models, and a pack's own block is the only
     * thing that proves all three agree about the same name.
     */
    @GameTest()
    public void aPackBlockPlacesAndReadsBack(GameTestHelper helper) {
        net.minecraft.world.level.block.Block block = BuiltInRegistries.BLOCK
            .getOptional(Platform.id("tp", "lamp")).orElse(null);
        if (block == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(STAND);
        helper.assertTrue(level.setBlockAndUpdate(at, block.defaultBlockState()),
            BLOCK + " could not be placed.");
        helper.assertBlockPresent(block, STAND);
        helper.succeed();
    }

    /**
     * A pack's block makes the sounds of the group its own `minecraft:sound` names.
     *
     * The lamp names glass in its behaviour definition and the pack ships no `blocks.json`, so a
     * block made from the definition alone keeps the stone a block falls back on.
     */
    @GameTest()
    public void aPackBlockSoundsLikeTheGroupItNames(GameTestHelper helper) {
        net.minecraft.world.level.block.Block block = BuiltInRegistries.BLOCK
            .getOptional(Platform.id("tp", "lamp")).orElse(null);
        if (block == null) {
            helper.succeed();
            return;
        }

        //? if >=26.4 {
        /*helper.assertTrue(block.defaultBlockState().getSounds()
                .equals(java.util.Optional.of(net.minecraft.world.level.block.sounds.BlockSoundSets.GLASS)),
        *///?} else {
        helper.assertTrue(block.defaultBlockState().getSoundType()
                == net.minecraft.world.level.block.SoundType.GLASS,
        //?}
            BLOCK + " names the glass sound group and does not sound like glass.");
        helper.succeed();
    }

    /**
     * A block's geometry reaches the Java model with its faces' material instances and the way its
     * item is shown.
     *
     * The lamp's shade names a `glow` material instance on its top face, which the lamp's own
     * `minecraft:material_instances` paints with a texture of its own, and its geometry states how
     * the item is turned in the inventory and lifted on a shelf. A face reading `#all` or a model
     * with no `display` is the converter having dropped both.
     */
    @GameTest()
    public void aBlockModelKeepsItsMaterialInstancesAndItsItemDisplay(GameTestHelper helper) {
        ConvertedPack pack = ActiveAddons.active().converted().stream()
            .filter(one -> Files.isRegularFile(lampModel(one)))
            .findFirst().orElse(null);
        if (pack == null) {
            helper.succeed();
            return;
        }

        com.google.gson.JsonObject model;
        try {
            model = com.google.gson.JsonParser.parseString(Files.readString(lampModel(pack)))
                .getAsJsonObject();
        } catch (IOException unreadable) {
            helper.fail("The converted lamp model could not be read: " + unreadable.getMessage());
            return;
        }

        String shadeTop = model.getAsJsonArray("elements").get(1).getAsJsonObject()
            .getAsJsonObject("faces").getAsJsonObject("up").get("texture").getAsString();
        helper.assertTrue(shadeTop.equals("#glow"),
            "The lamp's shade top names the glow instance and wears " + shadeTop + ".");
        helper.assertTrue(model.getAsJsonObject("textures").has("glow"),
            "The lamp's model declares no texture for its glow instance.");

        com.google.gson.JsonObject display = model.getAsJsonObject("display");
        helper.assertTrue(display != null && display.has("gui"),
            "The lamp's geometry says how its item is shown and the model carries no display.");
        helper.assertTrue(display.getAsJsonObject("gui").getAsJsonArray("rotation").get(1)
            .getAsFloat() == GUI_TURN, "The lamp's item is turned otherwise than its geometry says.");
        helper.assertTrue(!display.has("embedded"),
            "A display context Java has no form of reached the model.");
        helper.succeed();
    }

    /**
     * A block geometry's `bone_visibility` decides per state which bones reach the model.
     *
     * The crown's base is one cube, its cap two and its rim one. The cap is shown while `tp:uses` is
     * 2 and the rim, named in other capitals than the bone, never.
     */
    @GameTest()
    public void aBlockGeometryDrawsABoneOnlyInTheStatesItsVisibilityNames(GameTestHelper helper) {
        ConvertedPack pack = ActiveAddons.active().converted().stream()
            .filter(one -> Files.isRegularFile(crownModel(one, "crown")))
            .findFirst().orElse(null);
        if (pack == null) {
            helper.succeed();
            return;
        }

        for (int uses = 0; uses < 4; uses++) {
            int elements;
            try {
                String model = Files.readString(crownModel(pack, "crown_" + uses));
                elements = com.google.gson.JsonParser.parseString(model).getAsJsonObject()
                    .getAsJsonArray("elements").size();
            } catch (IOException unreadable) {
                helper.fail("The converted crown model could not be read: " + unreadable.getMessage());
                return;
            }
            int expected = uses == 2 ? 3 : 1;
            helper.assertTrue(elements == expected, "The crown with " + uses + " uses draws " + elements
                + " cubes where its bone visibility leaves " + expected + ".");
        }
        helper.succeed();
    }

    private static Path crownModel(ConvertedPack pack, String name) {
        return pack.root().resolve("assets").resolve("tp").resolve("models").resolve("block")
            .resolve(name + ".json");
    }

    /** The turn about the vertical axis the lamp's geometry gives its item in the inventory. */
    private static final float GUI_TURN = 45f;

    private static Path lampModel(ConvertedPack pack) {
        return pack.root().resolve("assets").resolve("tp").resolve("models").resolve("block")
            .resolve("lamp.json");
    }

    /**
     * A pack's block runs the event its own clock asks for.
     *
     * `minecraft:queued_ticking` names an interval and an event, and none of that chain exists
     * outside a running world: placing the block schedules the tick, the tick runs the event, and
     * the event writes one of the pack's own states back onto the block.
     */
    @GameTest()
    public void aPackBlockRunsItsScheduledEvent(GameTestHelper helper) {
        net.minecraft.world.level.block.Block block = BuiltInRegistries.BLOCK
            .getOptional(Platform.id("tp", "lamp")).orElse(null);
        Property<?> declared = block == null ? null : block.getStateDefinition().getProperty("tp_lit");
        if (!(declared instanceof BooleanProperty lit)) {
            helper.succeed();
            return;
        }

        BlockPos at = helper.absolutePos(STAND);
        helper.getLevel().setBlockAndUpdate(at, block.defaultBlockState().setValue(lit, false));
        helper.succeedWhen(() -> helper.assertTrue(helper.getBlockState(STAND).getValue(lit),
            BLOCK + " never ran the event its clock schedules."));
    }

    /**
     * Of the recipes matching one grid, the one with the lowest priority number crafts.
     *
     * Two planks recipes of the pack share the grid with the game's crafting table recipe, whose
     * priority is 0. The pack's is the one stating -1 and the other states 1, so the first of the
     * three in load order is not the answer.
     */
    @GameTest()
    public void theLowestRecipePriorityCrafts(GameTestHelper helper) {
        if (BuiltInRegistries.ITEM.getOptional(Platform.id("tp", "dust")).isEmpty()) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        CraftingInput grid = CraftingInput.of(2, 2, List.of(new ItemStack(Items.OAK_PLANKS),
            new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.OAK_PLANKS)));
        var crafted = level.getServer().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level);
        helper.assertTrue(crafted.isPresent(), "Four planks crafted nothing.");
        String id = Platform.idOf(crafted.get().id()).toString();
        helper.assertTrue(id.equals("tp:dust_from_planks_first"), "Four planks crafted " + id + ".");
        helper.succeed();
    }

    /**
     * `tp:zig` and `tp:zag` are mirror images stating `assume_symmetry` false, so each grid crafts
     * its own recipe and neither matches the other's grid, as Mojang's documentation example has it.
     */
    @GameTest()
    public void aRecipeNotAssumingSymmetryMatchesOnlyItsOwnHand(GameTestHelper helper) {
        Item dust = BuiltInRegistries.ITEM.getOptional(Platform.id("tp", "dust")).orElse(null);
        if (dust == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        for (boolean stickFirst : new boolean[] {true, false}) {
            List<ItemStack> row = stickFirst ? List.of(new ItemStack(Items.STICK), new ItemStack(dust))
                : List.of(new ItemStack(dust), new ItemStack(Items.STICK));
            String expected = stickFirst ? "tp:zig" : "tp:zag";
            String crafted = level.getServer().getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(2, 1, row), level)
                .map(holder -> Platform.idOf(holder.id()).toString()).orElse("nothing");
            helper.assertTrue(crafted.equals(expected), "A grid for " + expected + " crafted " + crafted + ".");
        }
        helper.succeed();
    }

    /**
     * A recipe unlocked by the `AlwaysUnlocked` context is in every player's book from the start.
     *
     * The converted advancement waits on the tick trigger, so one tick of a player is all it takes,
     * and the recipe asks for no unlock toast.
     */
    @GameTest()
    public void anAlwaysUnlockedRecipeIsKnownToEveryPlayer(GameTestHelper helper) {
        if (BuiltInRegistries.ITEM.getOptional(Platform.id("tp", "dust")).isEmpty()) {
            helper.succeed();
            return;
        }

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ResourceKey<Recipe<?>> recipe = ResourceKey.create(Registries.RECIPE, Platform.id("tp", "shard_cut"));
        helper.assertFalse(player.getRecipeBook().contains(recipe), "A new player already knew the recipe.");
        CriteriaTriggers.TICK.trigger(player);
        helper.assertTrue(player.getRecipeBook().contains(recipe), "The recipe stayed locked after a tick.");
        helper.assertFalse(helper.getLevel().getServer().getRecipeManager().byKey(recipe).orElseThrow()
            .value().showNotification(), "The recipe asks for an unlock toast it never earns.");
        helper.succeed();
    }

    /**
     * A recipe unlocked by a game event is unlocked by the Java criterion met at that moment.
     *
     * `tp:dust_soaked` is `PlayerInWater` and `tp:dust_hoarded` `PlayerHasManyItems`, which take
     * water entered and ten occupied slots. `tp:dust_hidden` is `None`: it crafts and nothing
     * unlocks it.
     */
    @GameTest()
    public void aRecipeUnlockedByAGameEventWaitsForThatEvent(GameTestHelper helper) {
        if (BuiltInRegistries.ITEM.getOptional(Platform.id("tp", "dust")).isEmpty()) {
            helper.succeed();
            return;
        }

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ResourceKey<Recipe<?>> soaked = ResourceKey.create(Registries.RECIPE, Platform.id("tp", "dust_soaked"));
        ResourceKey<Recipe<?>> hoarded = ResourceKey.create(Registries.RECIPE, Platform.id("tp", "dust_hoarded"));
        ResourceKey<Recipe<?>> hidden = ResourceKey.create(Registries.RECIPE, Platform.id("tp", "dust_hidden"));

        CriteriaTriggers.ENTER_BLOCK.trigger(player, Blocks.STONE.defaultBlockState());
        helper.assertFalse(player.getRecipeBook().contains(soaked), "Entering stone unlocked tp:dust_soaked.");
        CriteriaTriggers.ENTER_BLOCK.trigger(player, Blocks.WATER.defaultBlockState());
        helper.assertTrue(player.getRecipeBook().contains(soaked), "Entering water left tp:dust_soaked locked.");

        ItemStack stick = new ItemStack(Items.STICK);
        for (int slot = 0; slot < 9; slot++) player.getInventory().setItem(slot, stick.copy());
        CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), stick);
        helper.assertFalse(player.getRecipeBook().contains(hoarded), "Nine slots unlocked tp:dust_hoarded.");
        player.getInventory().setItem(9, stick.copy());
        CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), stick);
        helper.assertTrue(player.getRecipeBook().contains(hoarded), "Ten slots left tp:dust_hoarded locked.");

        CriteriaTriggers.TICK.trigger(player);
        helper.assertFalse(player.getRecipeBook().contains(hidden), "A context of None unlocked tp:dust_hidden.");
        helper.assertTrue(helper.getLevel().getServer().getRecipeManager().byKey(hidden).isPresent(),
            "tp:dust_hidden was not converted.");
        helper.assertTrue(ActiveAddons.gaps().gaps().stream().noneMatch(gap -> gap.contains("recipe unlock context")),
            "An unlock context was reported: " + ActiveAddons.gaps().gaps());
        helper.succeed();
    }

    /**
     * A block's `tag:` components are its tags wherever a pack asks about one.
     *
     * The pillar carries `tag:tp:sturdy` and `tag:carvable`, and the lamp neither.
     */
    @GameTest()
    public void aBlocksTagComponentsAreItsTags(GameTestHelper helper) {
        Block pillar = BuiltInRegistries.BLOCK.getOptional(Platform.id("tp", "pillar")).orElse(null);
        Block lamp = BuiltInRegistries.BLOCK.getOptional(Platform.id("tp", "lamp")).orElse(null);
        if (pillar == null || lamp == null) {
            helper.succeed();
            return;
        }

        Descriptor any = Descriptor.tryFrom(JsonParser.parseString("{\"tags\": \"q.any_tag('tp:sturdy')\"}"));
        Descriptor all = Descriptor.tryFrom(
            JsonParser.parseString("{\"tags\": \"q.all_tags('tp:sturdy', 'carvable')\"}"));
        helper.assertTrue(any.matches(pillar.defaultBlockState()), "q.any_tag missed tp:pillar's tag:tp:sturdy.");
        helper.assertTrue(all.matches(pillar.defaultBlockState()), "q.all_tags missed tp:pillar's tag:carvable.");
        helper.assertFalse(any.matches(lamp.defaultBlockState()), "q.any_tag found tp:sturdy on tp:lamp.");
        helper.succeed();
    }

    /**
     * `tp:smoulder` states a grass tint as noise, a humidity and a taiga village type, and its Java
     * biome carries the swamp's grass modifier, fire burning out sooner and the tag taiga villages
     * generate in.
     */
    @GameTest()
    public void aBiomesGrassNoiseHumidityAndVillageTypeReachTheJavaBiome(GameTestHelper helper) {
        var smoulder = helper.getLevel().registryAccess().lookupOrThrow(Registries.BIOME)
            .get(ResourceKey.create(Registries.BIOME, Platform.id("tp", "smoulder"))).orElse(null);
        if (smoulder == null) {
            helper.succeed();
            return;
        }

        helper.assertTrue(smoulder.value().getSpecialEffects().grassColorModifier()
            == BiomeSpecialEffects.GrassColorModifier.SWAMP, "tp:smoulder's grass noise is not the swamp modifier.");
        helper.assertTrue(Boolean.TRUE.equals(smoulder.value().getAttributes()
            .applyModifier(EnvironmentAttributes.INCREASED_FIRE_BURNOUT, false)),
            "tp:smoulder's humidity does not make fire burn out sooner.");
        helper.assertTrue(smoulder.is(BiomeTags.HAS_VILLAGE_TAIGA),
            "tp:smoulder is not where taiga villages generate.");
        helper.assertFalse(smoulder.is(BiomeTags.HAS_VILLAGE_PLAINS), "tp:smoulder is where plains villages generate.");
        helper.succeed();
    }

    /**
     * A fence, a bar and a wall reach a block only on the sides its connection rule enables.
     *
     * The pillar enables north and south, so a neighbour on either of those joins it and one to the
     * east or the west keeps its arm on that side down.
     */
    @GameTest()
    public void aConnectionRuleNamesTheSidesNeighboursReach(GameTestHelper helper) {
        Block pillar = BuiltInRegistries.BLOCK.getOptional(Platform.id("tp", "pillar")).orElse(null);
        if (pillar == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        BlockPos middle = helper.absolutePos(STAND);
        for (Block reaching : List.of(Blocks.OAK_FENCE, Blocks.IRON_BARS, Blocks.COBBLESTONE_WALL)) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                level.setBlockAndUpdate(middle.relative(side), reaching.defaultBlockState());
            }
            level.setBlockAndUpdate(middle, pillar.defaultBlockState());

            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockState neighbour = level.getBlockState(middle.relative(side));
                boolean reached = reaching == Blocks.COBBLESTONE_WALL
                    ? neighbour.getValue(WALL_SIDES.get(side.getOpposite())) != WallSide.NONE
                    : neighbour.getValue(ARMS.get(side.getOpposite()));
                helper.assertTrue(reached == (side.getAxis() == Direction.Axis.Z),
                    "A " + reaching.getName().getString() + " to the " + side.getName()
                        + (reached ? " joined" : " stayed away from") + " tp:pillar.");
            }

            for (Direction side : Direction.Plane.HORIZONTAL) {
                level.setBlockAndUpdate(middle.relative(side), Blocks.AIR.defaultBlockState());
            }
            level.setBlockAndUpdate(middle, Blocks.AIR.defaultBlockState());
        }
        helper.succeed();
    }

    /**
     * `only_fences` lets a wooden fence reach `tp:paling` and keeps a nether brick fence, a pane
     * and a wall away, as Mojang's documentation says.
     */
    @GameTest()
    public void aConnectionRuleForFencesAdmitsOnlyWoodenFences(GameTestHelper helper) {
        Block paling = BuiltInRegistries.BLOCK.getOptional(Platform.id("tp", "paling")).orElse(null);
        if (paling == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        BlockPos middle = helper.absolutePos(STAND);
        for (Block reaching : List.of(Blocks.OAK_FENCE, Blocks.NETHER_BRICK_FENCE, Blocks.IRON_BARS,
            Blocks.COBBLESTONE_WALL)) {
            level.setBlockAndUpdate(middle, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(middle.north(), reaching.defaultBlockState());
            level.setBlockAndUpdate(middle, paling.defaultBlockState());
            BlockState neighbour = level.getBlockState(middle.north());
            boolean reached = reaching == Blocks.COBBLESTONE_WALL
                ? neighbour.getValue(WALL_SIDES.get(Direction.SOUTH)) != WallSide.NONE
                : neighbour.getValue(ARMS.get(Direction.SOUTH));
            helper.assertTrue(reached == (reaching == Blocks.OAK_FENCE), "A " + reaching.getName().getString()
                + (reached ? " joined" : " stayed away from") + " tp:paling.");
        }
        helper.succeed();
    }

    /**
     * `tp:step`'s stair support is full on the side `minecraft:cardinal_direction` names and on the
     * face of its slab, and turned upside down in the `minecraft:vertical_half` `top` half.
     */
    @GameTest()
    public void aStairSupportFollowsItsDirectionAndHalf(GameTestHelper helper) {
        Block step = BuiltInRegistries.BLOCK.getOptional(Platform.id("tp", "step")).orElse(null);
        if (step == null) {
            helper.succeed();
            return;
        }

        ServerLevel level = helper.getLevel();
        BlockPos middle = helper.absolutePos(STAND);
        IntegerProperty cardinal =
            (IntegerProperty) step.getStateDefinition().getProperty("minecraft_cardinal_direction");
        IntegerProperty half = (IntegerProperty) step.getStateDefinition().getProperty("minecraft_vertical_half");
        // The traits list north, south, east and west, then bottom and top.
        List<Direction> sides = List.of(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST);
        for (int top = 0; top < 2; top++) {
            for (Direction raised : sides) {
                BlockState state = step.defaultBlockState()
                    .setValue(cardinal, sides.indexOf(raised))
                    .setValue(half, top);
                level.setBlockAndUpdate(middle, state);
                Direction slab = top == 1 ? Direction.UP : Direction.DOWN;
                for (Direction face : Direction.values()) {
                    boolean full = face == raised || face == slab;
                    helper.assertTrue(state.isFaceSturdy(level, middle, face) == full, "tp:step raised to the "
                        + raised.getName() + (top == 1 ? " upside down" : "") + " is "
                        + (full ? "not " : "") + "sturdy on its " + face.getName() + " face.");
                }
            }
        }
        helper.succeed();
    }

    /**
     * A pack's block runs the event it names for whoever stands on it.
     *
     * Java calls `stepOn` from the entity's own movement, so a mob that lands on the block is what
     * fires `minecraft:on_step_on` and what the event then writes into the block's states.
     */
    @GameTest()
    public void aPackBlockRunsItsStepOnEvent(GameTestHelper helper) {
        net.minecraft.world.level.block.Block block = BuiltInRegistries.BLOCK
            .getOptional(Platform.id("tp", "lamp")).orElse(null);
        Property<?> declared = block == null ? null : block.getStateDefinition().getProperty("tp_level");
        if (!(declared instanceof IntegerProperty steps)) {
            helper.succeed();
            return;
        }

        helper.getLevel().setBlockAndUpdate(helper.absolutePos(STAND),
            block.defaultBlockState().setValue(steps, 0));
        // 26.2 moved the vanilla entity types out of the class that builds them.
        //? if >=26.2 {
        helper.spawnWithNoFreeWill(net.minecraft.world.entity.EntityTypes.PIG, STAND.above());
        //?} else {
        /*helper.spawnWithNoFreeWill(EntityType.PIG, STAND.above());
        *///?}
        helper.succeedWhen(() -> helper.assertTrue(helper.getBlockState(STAND).getValue(steps) == 2,
            BLOCK + " never ran the event it names for whoever steps on it."));
    }

    /**
     * The items and spawn eggs a pack declares are registered under its own namespace.
     *
     * A spawn egg is registered separately from the item it belongs beside, and both used to be
     * drawn from a texture nothing had stitched, so their presence is worth asserting on.
     */
    @GameTest()
    public void aPackRegistersItsItemsAndEggs(GameTestHelper helper) {
        if (AddonEntities.typeOf(ENTITY) == null) {
            helper.succeed();
            return;
        }

        Item wand = BuiltInRegistries.ITEM.getOptional(Platform.id("tp", "wand")).orElse(null);
        helper.assertTrue(wand != null, "The pack's own item was never registered.");

        Item egg = BuiltInRegistries.ITEM.getOptional(Platform.id("tp", "ember_spawn_egg")).orElse(null);
        helper.assertTrue(egg != null, "The pack's spawn egg was never registered.");
        helper.assertTrue(AddonItems.all().containsKey("tp:wand"),
            "The mod lost track of an item it registered.");
        helper.succeed();
    }

    /**
     * A pack's particle effects are registered and can be asked for by name.
     *
     * The type has to exist on both sides: a server names it to tell a client to run it, and a
     * client needs the same name to know what it was told.
     */
    @GameTest()
    public void aPackRegistersItsParticles(GameTestHelper helper) {
        if (AddonEntities.typeOf(ENTITY) == null) {
            helper.succeed();
            return;
        }

        helper.assertFalse(AddonParticles.all().isEmpty(),
            "A pack shipping particle effects registered none of them.");
        AddonParticles.all().keySet().forEach(identifier ->
            helper.assertTrue(AddonParticles.typeOf(identifier) != null,
                identifier + " was read but never registered."));
        helper.succeed();
    }

    /**
     * A texel the pack marks the way Bedrock marks a cut-out one reaches the game drawn.
     *
     * Bedrock's alpha test keeps every texel carrying any alpha and Java's cutout shader keeps only
     * those above a tenth, so a region a pack wrote at alpha three is drawn by one edition and
     * thrown away by the other. Nothing about that is visible in a count: the file is converted, the
     * model finds it, and the entity is simply drawn without whatever the region held. What the
     * conversion has to do instead is raise it, and this reads the written file back to say it did.
     */
    @GameTest()
    public void aMarkedTexelIsConvertedOpaque(GameTestHelper helper) {
        if (ActiveAddons.active().converted().stream()
            .noneMatch(one -> one.texturePaths().containsKey(MARKED_TEXTURE))) {
            helper.succeed();
            return;
        }

        BufferedImage image = convertedTexture(MARKED_TEXTURE);
        helper.assertTrue(image != null, "The converted " + MARKED_TEXTURE + " could not be read.");

        helper.assertTrue(image.getRGB(0, 0) >>> 24 == 0xFF,
            "A texel the pack marked as drawn was converted too faint for Java's cutout to keep it.");
        helper.assertTrue(image.getRGB(image.getWidth() - 1, image.getHeight() - 1) >>> 24 == 0,
            "A texel the pack left empty was converted opaque.");
        helper.succeed();
    }

    /**
     * A pack shipping several forms of itself is loaded as the one its author put highest.
     *
     * The synthetic pack paints its sprite three times over, once in the pack itself and once in
     * each of its two subpacks, and leaves the low one last in the manifest so a reader taking the
     * last entry rather than the highest tier picks the wrong one. The body colour of the converted
     * texture is what says which of the three the converter read.
     */
    @GameTest()
    public void aPackIsLoadedAsItsHighestSubpack(GameTestHelper helper) {
        BedrockPack pack = McAddon.packs().packs().stream()
            .filter(one -> one.subpackName() != null)
            .findFirst().orElse(null);
        if (pack == null) {
            helper.succeed();
            return;
        }

        helper.assertTrue("Bright sprite".equals(pack.subpackName()),
            "The pack was loaded as " + pack.subpackName() + " rather than as its highest subpack.");

        BufferedImage image = convertedTexture(MARKED_TEXTURE);
        helper.assertTrue(image != null, "The converted " + MARKED_TEXTURE + " could not be read.");
        helper.assertTrue((image.getRGB(0, 31) & 0xFFFFFF) == BRIGHT_SPRITE_BODY,
            "The converted sprite was drawn from a form of the pack other than the chosen subpack.");
        helper.succeed();
    }

    /**
     * The settings a pack declares reach the two places that read one.
     *
     * A world nobody changed them in holds the `default` the manifest states, and the server's
     * Molang and its script have to agree on that or a pack sees its slider through its script and
     * its own default through its models.
     */
    @GameTest()
    public void aPacksOwnSettingsReadBackAtTheirDeclaredValues(GameTestHelper helper) {
        if (PackSettings.WORLD.values().isEmpty()) {
            helper.succeed();
            return;
        }

        helper.assertTrue(PackSettings.WORLD.of("tp:ember_glows").enabled(),
            "A toggle the pack ships switched on read back switched off.");
        helper.assertTrue(PackSettings.WORLD.of("tp:ember_heat").number() == 5.0,
            "A slider the pack ships at five read back at "
                + PackSettings.WORLD.of("tp:ember_heat").number() + ".");
        helper.assertTrue(PackSettings.WORLD.of("tp:ember_mood").selected("restless"),
            "The dropdown answered with an option the pack did not ship it at.");
        helper.assertTrue(!PackSettings.WORLD.of("tp:ember_mood").selected("calm"),
            "The dropdown answered yes to an option it is not set to.");
        helper.assertTrue(PackSettings.WORLD.of("tp:ember_overdriven").number() == 8.0,
            "A slider shipped at 11 beside a maximum of 10 and a step of 4 read back at "
                + PackSettings.WORLD.of("tp:ember_overdriven").number() + ", not at 8.");
        helper.assertTrue(PackSettings.WORLD.of("tp:ember_drift").selected("north"),
            "A dropdown shipped at an option it does not list was not set to its first one.");
        helper.assertTrue(PackSettings.WORLD.values().get("tp:ember_glows") == Boolean.TRUE,
            "A script reading the pack settings is answered differently from the pack's own Molang.");
        helper.succeed();
    }

    /**
     * Everything the loaded packs asked for and did not get is named rather than lost.
     *
     * The register is what `/mcaddon entities` reads, and its worth is in being able to say nothing
     * as well as something. A line without a name or a count would be neither.
     */
    @GameTest()
    public void whatIsUnimplementedIsNamed(GameTestHelper helper) {
        McAddon.packs().packs().forEach(pack ->
            helper.assertTrue(pack.displayName() != null, "A loaded pack has no name."));

        ActiveAddons.gaps().gaps().stream().skip(1).forEach(line ->
            helper.assertTrue(line.contains("minecraft:") || line.contains("tp:") || line.contains(" x"),
                "A reported gap does not name what was missing: " + line));
        helper.succeed();
    }

    /**
     * A pack's lighting and atmospherics leave the overworld's day as Java runs it.
     *
     * Bedrock reads both only under Vibrant Visuals, and neither changes what a mob or a daylight
     * detector sees there, so the overworld is given no timeline of a pack's own.
     */
    @GameTest()
    public void aPackSkyLeavesTheOverworldsDayAlone(GameTestHelper helper) {
        for (ConvertedPack pack : ActiveAddons.active().converted()) {
            int given = PlatformWorldgen.overworldTimelines(helper.getLevel(), pack.namespace());
            helper.assertTrue(given <= 0, "The overworld was given " + given + " timelines of "
                + pack.namespace() + ".");
        }
        helper.succeed();
    }

    /** The image a pack's texture was written as, or null where nothing wrote one. */
    private static BufferedImage convertedTexture(String texture) {
        Path file = convertedFile(texture, "");
        if (file == null) return null;

        try {
            return ImageIO.read(file.toFile());
        } catch (IOException unreadable) {
            return null;
        }
    }

    /** Where a pack's texture, with `suffix` after its name, is written, or null for a texture no pack has. */
    private static Path convertedFile(String texture, String suffix) {
        ConvertedPack pack = ActiveAddons.active().converted().stream()
            .filter(one -> one.texturePaths().containsKey(texture))
            .findFirst().orElse(null);
        if (pack == null) return null;

        String mapped = pack.texturePaths().get(texture);
        int colon = mapped.indexOf(':');
        return pack.root().resolve("assets").resolve(mapped.substring(0, colon))
            .resolve("textures").resolve(mapped.substring(colon + 1) + suffix + ".png");
    }

    /**
     * An entity's sidecars carry no add-on mark, so Bedbug Vibrant reads an entity texture's heightmap
     * as labPBR heights: its `_n` keeps each height in alpha over a flat normal, where a block's holds
     * Bedrock's edge slopes. The test pack's `terrace` rises 16 a column.
     */
    @GameTest()
    public void anEntityTexturesHeightmapIsWrittenAsHeights(GameTestHelper helper) {
        Path file = convertedFile("textures/entity/terrace", "_n");
        if (file == null) {
            helper.succeed();
            return;
        }
        try {
            BufferedImage normals = ImageIO.read(file.toFile());
            for (int column = 0; column < 16; column++) {
                int texel = normals.getRGB(column, 0);
                int wanted = column * 16 << 24 | 0x7F7FFF;
                helper.assertTrue(texel == wanted, "column " + column + " of terrace_n is "
                    + Integer.toHexString(texel) + ", where the height " + column * 16 + " over a flat normal is "
                    + Integer.toHexString(wanted) + ".");
            }
        } catch (IOException unreadable) {
            helper.fail("terrace_n could not be read: " + unreadable);
        }
        helper.succeed();
    }

    /**
     * Bedrock refuses a texture set naming its heightmap as a number, or both a heightmap and a normal
     * map, whole: the block draws the missing texture, magenta and black, with no maps, so the face
     * keeps its own normal and a roughness of one (FINDINGS-RE 106.3). The test pack's `numeric` and
     * `twofold` sets are one of each over a grey texture.
     */
    @GameTest()
    public void aRefusedTextureSetDrawsTheMissingTextureWithNoMaps(GameTestHelper helper) {
        for (String texture : List.of("textures/blocks/numeric", "textures/blocks/twofold")) {
            BufferedImage image = convertedTexture(texture);
            if (image == null) continue;
            int magenta = image.getRGB(0, 0) & image.getRGB(8, 8) & 0xFFFFFF;
            int black = (image.getRGB(8, 0) | image.getRGB(0, 8)) & 0xFFFFFF;
            helper.assertTrue(magenta == 0xFC00FF && black == 0, texture + " was written with "
                + Integer.toHexString(magenta) + " top left and bottom right and " + Integer.toHexString(black)
                + " in the other quadrants, though Bedrock draws a refused set's texture as its missing texture.");
            for (String suffix : List.of("_n", "_s", "_emissive")) {
                helper.assertFalse(Files.exists(convertedFile(texture, suffix)),
                    texture + suffix + " was written, though a refused set keeps no maps.");
            }
        }
        helper.succeed();
    }

    /**
     * The fog a pack ships is read, and its two distances mean what the file said they meant.
     *
     * `render_distance_type` decides whether a distance is blocks or a multiple of the render
     * distance, and the render distance belongs to the client, so the multiple is what the server
     * keeps. A file read the other way puts the fog on the player's nose.
     */
    @GameTest()
    public void aPackFogIsReadWithItsOwnDistances(GameTestHelper helper) {
        FogDefinition fog = AddonFogs.definitionOf(FOG);
        if (fog == null) {
            helper.succeed();
            return;
        }

        FogDefinition.Medium air = fog.air();
        helper.assertTrue(air.scaledToRenderDistance(), FOG + " lost the render distance it scales to.");
        helper.assertTrue(air.inBlocks(160f).end() > air.inBlocks(160f).start(), FOG + " ends before it starts.");
        helper.assertTrue(air.red() > 0f || air.green() > 0f || air.blue() > 0f,
            FOG + " came out black, so its colour was not read.");
        helper.succeed();
    }

    /**
     * The health a pack states as two numbers reaches the entity as two numbers.
     *
     * Bedrock's `value` is where the entity starts and its `max` is the ceiling it can be healed to.
     * Reading `value` as the ceiling gives a mob that can never be healed past what it spawned with,
     * and nothing reports it because the component is named as implemented either way.
     */
    @GameTest()
    public void aPackEntityStartsBelowTheCeilingItsPackGaveIt(GameTestHelper helper) {
        EntityType<?> type = AddonEntities.typeOf(HURT_ENTITY);
        if (type == null) {
            helper.succeed();
            return;
        }

        Entity spawned = PlatformMobs.createMob(type, helper.getLevel());
        helper.assertTrue(spawned instanceof net.minecraft.world.entity.LivingEntity,
            HURT_ENTITY + " is not something that can be hurt.");

        net.minecraft.world.entity.LivingEntity living = (net.minecraft.world.entity.LivingEntity) spawned;
        helper.assertTrue(living.getMaxHealth() == 20f,
            HURT_ENTITY + " asked for a ceiling of 20 and got " + living.getMaxHealth() + ".");
        helper.assertTrue(living.getHealth() == 6f,
            HURT_ENTITY + " asked to start at 6 and started at " + living.getHealth() + ".");
        helper.succeed();
    }

    /**
     * A goal runs at the priority and the speed its pack gave it.
     *
     * Bedrock and Java both order goals by a number where lower wins. A goal read without that
     * number runs in the order the components happened to be written in, which no count of
     * components can see: the component is named as implemented either way and the entity simply
     * does the wrong thing first.
     */
    @GameTest()
    public void aPackEntitysGoalsRunAtTheirDeclaredPriority(GameTestHelper helper) {
        EntityType<?> type = AddonEntities.typeOf(HURT_ENTITY);
        if (type == null) {
            helper.succeed();
            return;
        }

        Entity spawned = PlatformMobs.createMob(type, helper.getLevel());
        helper.assertTrue(spawned instanceof AddonEntity, HURT_ENTITY + " is not an add-on entity.");

        // The pack gives its stroll a priority of three, which is neither the first nor the last
        // of the goals it declares, so a count-up would land on a different number.
        AddonEntity addon = (AddonEntity) spawned;
        helper.assertTrue(addon.goalPriorities().contains(3),
            HURT_ENTITY + " runs its goals at " + addon.goalPriorities()
                + " rather than at the priority its pack declared.");
        helper.succeed();
    }
}
