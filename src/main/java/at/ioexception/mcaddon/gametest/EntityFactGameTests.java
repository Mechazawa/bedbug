package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.bedrock.entity.EntityReference;
import at.ioexception.mcaddon.bedrock.molang.MolangParser;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.server.ServerSession;
import at.ioexception.mcaddon.util.Json;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;

import java.util.Map;

/**
 * A filter test and the Molang query of the same name ask one fact about an entity, so each fact is
 * read both ways here and the two have to give the same answer, the one Bedrock gives.
 */
public final class EntityFactGameTests {
    private static final BlockPos STAND = new BlockPos(1, 1, 1);

    /** How far the walker is moved each tick, with no velocity of its own. */
    private static final double STEP = 0.1;

    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void anEntityMovedWithNoVelocityIsMovingAndOneWithVelocityStandingStillIsNot(GameTestHelper helper) {
        Mob walker = mob(helper, "pig", STAND);
        walker.setNoGravity(true);
        Mob held = mob(helper, "pig", STAND.east(3));
        held.setDeltaMovement(0.5, 0, 0);
        helper.onEachTick(() -> walker.setPos(walker.getX() + STEP, walker.getY(), walker.getZ()));

        helper.succeedWhen(() -> {
            helper.assertTrue(walker.tickCount > 2, "The walker has not taken a step yet.");
            agree(helper, walker, "is_moving", true);
            agree(helper, held, "is_moving", false);
        });
    }

    /** The speed filters read the last step in blocks a second: here 0.1 east and 0.05 up a tick. */
    @GameTest(structure = "fabric-gametest-api-v1:empty", maxTicks = 40)
    public void theSpeedFiltersReadTheLastStepInBlocksASecond(GameTestHelper helper) {
        Mob climber = mob(helper, "pig", STAND);
        climber.setNoGravity(true);
        helper.onEachTick(() -> climber.setPos(climber.getX() + STEP, climber.getY() + STEP / 2, climber.getZ()));

        helper.succeedWhen(() -> {
            helper.assertTrue(climber.tickCount > 2, "The climber has not taken a step yet.");
            speed(helper, climber, "speed", Math.hypot(2, 1));
            speed(helper, climber, "horizontal_speed", 2);
            speed(helper, climber, "vertical_speed", 1);
        });
    }

    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void anEntityInTheSittingOrSleepingPoseSitsOrSleepsBothWays(GameTestHelper helper) {
        Mob sitter = mob(helper, "pig", STAND);
        sitter.setPose(Pose.SITTING);
        Mob sleeper = mob(helper, "pig", STAND.east(3));
        sleeper.setPose(Pose.SLEEPING);

        agree(helper, sitter, "is_sitting", true);
        agree(helper, sitter, "is_sleeping", false);
        agree(helper, sleeper, "is_sleeping", true);
        agree(helper, sleeper, "is_sitting", false);
        helper.succeed();
    }

    /** `q.is_laying` asks for a block lain on, which the sleeping pose alone does not give. */
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void anEntityLyingInABedIsLayingAndOneOnlyInTheSleepingPoseIsNot(GameTestHelper helper) {
        NapperGameTests.bed(helper, STAND);
        Mob bedded = mob(helper, "villager", STAND);
        bedded.startSleeping(helper.absolutePos(STAND));
        Mob posed = mob(helper, "villager", STAND.east(3));
        posed.setPose(Pose.SLEEPING);

        helper.assertTrue(query(bedded, "q.is_laying"), "A mob lying in its bed is not laying.");
        helper.assertFalse(query(posed, "q.is_laying"), "A mob in the sleeping pose alone is laying.");
        helper.assertTrue(query(posed, "q.is_laying_down"), "A mob in the sleeping pose is not laying down.");
        helper.succeed();
    }

    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aMobWithATargetHasOneBothWays(GameTestHelper helper) {
        Mob hunter = mob(helper, "zombie", STAND);
        Mob prey = mob(helper, "pig", STAND.east(3));
        agree(helper, hunter, "has_target", false);

        hunter.setTarget(prey);
        agree(helper, hunter, "has_target", true);
        agree(helper, prey, "has_target", false);

        // A client is sent no target, so a pack's own entity publishes whether it has one.
        AddonEntity brute = BehaviourGameTests.spawn(helper, "tp:brute", STAND.south(3));
        if (brute != null) {
            brute.setTarget(prey);
            helper.assertTrue(Boolean.TRUE.equals(brute.value("has_target")),
                "tp:brute took a target and published no has_target.");
            brute.setTarget(null);
            helper.assertTrue(Boolean.FALSE.equals(brute.value("has_target")),
                "tp:brute lost its target and still published has_target.");
        }
        helper.succeed();
    }

    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aYoungMobAndAFleeingOneAnswerBothWays(GameTestHelper helper) {
        Mob piglet = mob(helper, "pig", STAND);
        ((net.minecraft.world.entity.AgeableMob) piglet).setBaby(true);
        Mob grown = mob(helper, "pig", STAND.east(3));
        ServerSession.stateOf(grown).setProperty(grown.getUUID(), "is_avoiding_mobs", true);

        agree(helper, piglet, "is_baby", true);
        agree(helper, grown, "is_baby", false);
        agree(helper, grown, "is_avoiding_mobs", true);
        agree(helper, piglet, "is_avoiding_mobs", false);
        helper.assertTrue(filter(grown, Map.of("test", "has_property", "value", "is_avoiding_mobs"))
                && query(grown, "q.has_property('is_avoiding_mobs')"),
            "has_property did not find the property both ways.");
        helper.succeed();
    }

    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void theMoonPhaseIsTheSameBothWays(GameTestHelper helper) {
        Mob pig = mob(helper, "pig", STAND);
        int phase = Platform.moonPhase(pig.level(), pig.blockPosition());

        helper.assertTrue(filter(pig, Map.of("test", "moon_phase", "value", phase)),
            "The moon_phase filter did not read phase " + phase + ".");
        helper.assertTrue(filter(pig, Map.of("test", "moon_phase", "value", String.valueOf(phase))),
            "The moon_phase filter did not read phase " + phase + " written as a string.");
        // A value that is no number reads as the default and is named.
        filter(pig, Map.of("test", "moon_phase", "value", "full moon"));
        helper.assertTrue(at.ioexception.mcaddon.pack.GapReport.SHARED.answers().stream()
            .anyMatch(line -> line.contains("\"full moon\"")), "The moon_phase value \"full moon\" was not named.");
        double read = MolangParser.parse("q.moon_phase").evaluate(scope(pig)).number();
        helper.assertTrue(read == phase, "q.moon_phase read " + read + " where the filter read " + phase + ".");
        helper.succeed();
    }

    /**
     * A biome tag is read as a biome filter reads it, the world tags by the world the biome belongs
     * to, both ways.
     */
    @GameTest(structure = "fabric-gametest-api-v1:empty")
    public void aBiomeTagIsReadTheSameBothWays(GameTestHelper helper) {
        Mob pig = mob(helper, "pig", STAND);
        BlockPos at = pig.blockPosition();
        MinecraftServer server = helper.getLevel().getServer();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
            "fillbiome " + (at.getX() - 2) + " " + (at.getY() - 2) + " " + (at.getZ() - 2) + " "
                + (at.getX() + 2) + " " + (at.getY() + 2) + " " + (at.getZ() + 2) + " minecraft:plains");

        for (String tag : new String[] {"plains", "overworld", "animal"}) biomeTag(helper, pig, tag, true);
        for (String tag : new String[] {"nether", "the_end", "desert", "ocean"}) biomeTag(helper, pig, tag, false);
        helper.succeed();
    }

    private static void biomeTag(GameTestHelper helper, Mob pig, String tag, boolean expected) {
        boolean byFilter = filter(pig, Map.of("test", "has_biome_tag", "value", tag));
        boolean byQuery = query(pig, "q.has_biome_tag('" + tag + "')");
        helper.assertTrue(byFilter == expected && byQuery == expected, "has_biome_tag " + tag + " in plains read "
            + byFilter + " as a filter and " + byQuery + " as a query, where Bedrock reads " + expected + ".");
    }

    private static void speed(GameTestHelper helper, Entity entity, String test, double expected) {
        boolean above = filter(entity, Map.of("test", test, "operator", ">", "value", expected - 0.01));
        boolean below = filter(entity, Map.of("test", test, "operator", "<", "value", expected + 0.01));
        helper.assertTrue(above && below, test + " is not " + expected + " blocks a second.");
    }

    private static void agree(GameTestHelper helper, Entity entity, String fact, boolean expected) {
        boolean byFilter = filter(entity, Map.of("test", fact));
        boolean byQuery = query(entity, "q." + fact);
        helper.assertTrue(byFilter == expected && byQuery == expected, fact + " read " + byFilter
            + " as a filter and " + byQuery + " as a query, where " + expected + " is right.");
    }

    private static boolean filter(Entity entity, Map<String, Object> test) {
        return Filter.parse(Json.parse(new com.google.gson.Gson().toJson(test)))
            .matches(new Filter.Context(entity, entity, null));
    }

    private static boolean query(Entity entity, String expression) {
        return MolangParser.parse(expression).evaluate(scope(entity)).truthy();
    }

    private static at.ioexception.mcaddon.bedrock.molang.MolangEnvironment scope(Entity entity) {
        return EntityReference.questions(entity, () -> ServerSession.stateOf(entity).properties(entity.getUUID()));
    }

    private static Mob mob(GameTestHelper helper, String name, BlockPos where) {
        Mob mob = (Mob) PlatformMobs.createMob(
            BuiltInRegistries.ENTITY_TYPE.getOptional(Platform.id("minecraft", name)).orElseThrow(),
            helper.getLevel());
        BlockPos at = helper.absolutePos(where);
        PlatformMobs.placeAt(mob, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        mob.setNoAi(true);
        helper.getLevel().addFreshEntity(mob);
        return mob;
    }
}
