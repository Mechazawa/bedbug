package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.animation.AnimationPlayer;
import at.ioexception.mcaddon.client.render.AddonEmitters;
import at.ioexception.mcaddon.client.render.AddonParticle;
import at.ioexception.mcaddon.client.render.Animators;
import at.ioexception.mcaddon.client.render.ScriptClock;
import at.ioexception.mcaddon.clientgametest.mixin.ParticleMotionAccessor;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.registry.ActiveAddons;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * A pack's particle effect started by Bedrock's `/particle` makes particles the way its file
 * describes, and Java's own `/particle` stays Java's.
 *
 * `tp:burst` emits all 24 of its particles at once from a point a fifth of a block above where it
 * was started, each leaving at three blocks a second, living 0.9 seconds, a tenth of a block across,
 * facing the camera and tinted `#FFB4E2FF`, which Bedrock writes alpha first.
 *
 * `tp:ember_trail` lives 1.2 seconds, turns only about the vertical to face the camera, and is
 * coloured from a gradient read at its age over its lifetime: a warm white at birth and `#FFE06010`
 * at 0.4, blended in between. Its emitter starts `tp:burst` as it is created and again from its own
 * timeline two seconds in, which is an effect starting another while the running ones are advanced.
 *
 * `tp:fade` is painted and sized by curves, one of each of the four kinds. `tp:shared`'s particles
 * read the variables their emitter goes on changing after their birth.
 *
 * The three `tp:plane_*` effects lie in a plane of their emitter, and the `tp:tether_plane*` effects in
 * the flare's frame. `tp:census` is painted by its own effect counts.
 */
public final class ParticleClientGameTest implements FabricClientGameTest {
    private static final double SPEED_TOLERANCE = 1e-4;
    private static final int PATIENCE = 100;
    private static final int LEFT_BEHIND_TICKS = 10;
    private static final double LEFT_BEHIND_STEP = 0.5;

    private static final int BURST_COUNT = 24;
    /** `tp:burst`'s three blocks a second, in the blocks a tick Java moves a particle by. */
    private static final double BURST_SPEED = 3.0 / 20;
    private static final int BURST_LIFETIME = 18;
    private static final double BURST_OFFSET = 0.2;
    private static final float BURST_SIZE = 0.1f;
    private static final int BURST_TINT = 0xFFB4E2FF;

    private static final int TRAIL_LIFETIME = 24;

    /** `tp:ember_trail`'s first two gradient stops, red, green, blue and alpha, and where the second is. */
    private static final float[] TRAIL_BIRTH = {1.0f, 0.85f, 0.35f, 1.0f};
    private static final float[] TRAIL_LATER = {0xE0 / 255f, 0x60 / 255f, 0x10 / 255f, 1.0f};
    private static final float TRAIL_LATER_AT = 0.4f;

    private static final float FADE_LIFETIME = 2.0f;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder()
            .adjustSettings(ui -> ui.setAllowCommands(true)).create()) {
            Worlds.waitForChunks(world);
            burst(context, world);
            typed(context, world);
            javas(context, world);
            trail(context, world);
            curves(context, world);
            scoped(context, world);
            shared(context, world);
            relooped(context, world);
            looped(context, world);
            ordered(context, world);
            cadence(context, world);
            frozen(context, world);
            capped(context, world);
            settling(context, world);
            flare(context, world);
            thud(context, world);
            bounce(context, world);
            skid(context, world);
            unmapped(context, world);
            planes(context, world);
            census(context, world);
            mobless(context, world);
            leftBehind(context, world);
        }
    }

    /**
     * `tp:plane_xy`, `tp:plane_xz` and `tp:plane_yz` lay their quad in a plane of the emitter's
     * transform, which for an emitter bound to nothing is the world's, each facing the positive third
     * axis. The camera looks away from every axis, so a quad facing it lies in none of the three
     * planes.
     */
    private static void planes(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("tp @p ~ ~ ~ 45 30");
        Worlds.waitForClient(context, client -> Math.abs(client.player.getYRot() - 45) < 0.1, PATIENCE,
            () -> "the player was turned to a yaw of 45 and the client never saw it.");
        laid(context, world, "tp:plane_xy", new Vector3f(0, 0, 1));
        laid(context, world, "tp:plane_xz", new Vector3f(0, 1, 0));
        laid(context, world, "tp:plane_yz", new Vector3f(1, 0, 0));
    }

    private static void laid(ClientGameTestContext context, TestSingleplayerContext world, String effect,
        Vector3f axis) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle " + effect + " ~ ~ ~3");
        Worlds.waitForClient(context, client -> !Born.of(effect).isEmpty(), PATIENCE,
            () -> effect + " emits one particle at once and none was made.");
        Vector3f face = context.computeOnClient(client -> face(Born.drawn(Born.of(effect).get(0).particle(),
            Worlds.camera(client))));
        Assert.that(face.dot(axis) > 0.999f, effect + " lies in the plane at right angles to " + axis
            + " and faces along it, and its quad faces " + face + ".");
    }

    /** The way a drawn quad faces, which is Java's quad normal turned by the quad's rotation. */
    private static Vector3f face(Born.Quad quad) {
        return quad.rotation().transform(new Vector3f(0, 0, 1));
    }

    /**
     * `animation.tp.wisp.stray` names the effect `stray`, which `tp:wisp`'s client entity does not
     * map. Bedrock plays nothing for it, so it is named among the answers as the pack's own loose
     * end rather than among the gaps.
     */
    private static void unmapped(ClientGameTestContext context, TestSingleplayerContext world) {
        Stage.build(context, world, "creative");
        world.getServer().runCommand("summon tp:wisp 0.5 " + (Stage.FLOOR + 1) + " 3.5");
        int wisp = Entities.waitForClientLiving(context, "tp:wisp").getId();
        // A clip plays only on an animator that is drawing the entity, so the wisp is drawn first.
        Worlds.waitForClient(context, client -> Animators.rootOf(wisp) != null, PATIENCE,
            () -> "The wisp was never drawn.");
        world.getServer().runCommand("bedrock playanimation @e[type=tp:wisp] animation.tp.wisp.stray");
        String line = "particle effect stray, which the client entity tp:wisp does not map";
        Worlds.waitForClient(context,
            client -> ActiveAddons.gaps().answers().stream().anyMatch(answer -> answer.contains(line)),
            PATIENCE, () -> "The unmapped effect is not named among the answers: " + ActiveAddons.gaps().answers());
        Assert.that(ActiveAddons.gaps().gaps().stream().noneMatch(gap -> gap.contains("particle stray")),
            () -> "The unmapped effect is named among the gaps: " + ActiveAddons.gaps().gaps());
    }

    /** The same effect typed by an operator, in Bedrock's words, starts the whole emitter. */
    private static void typed(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        context.runOnClient(client -> client.player.connection.sendCommand("bedrock particle tp:burst ~ ~1 ~3"));
        Worlds.waitForClient(context, client -> Born.of("tp:burst").size() >= BURST_COUNT, PATIENCE,
            () -> "/bedrock particle tp:burst typed by the player starts the pack's emitter of " + BURST_COUNT
                + " particles, and " + Born.of("tp:burst").size() + " were made.");
    }

    /**
     * `tp:fade` makes one particle that stands still for two seconds while four curves read off
     * `variable.particle_age` paint it: a linear curve its alpha, a bezier its red, a catmull-rom its
     * green and a bezier chain its size. The chain carries a `horizontal_range` of two, which
     * Bedrock ignores on a chain, so its nodes are read at the age itself.
     *
     * What the particle hands the frame is compared at two ages with each curve worked out here from
     * its own definition.
     */
    private static void curves(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:fade ~ ~1 ~3");
        Worlds.waitForClient(context, client -> !Born.of("tp:fade").isEmpty(), PATIENCE,
            () -> "tp:fade emits one particle at once and none was made.");
        Born.Particle fade = Born.of("tp:fade").get(0);

        for (float age : new float[] {0.5f, 1.4f}) {
            Worlds.waitForClient(context, client -> fade.age() >= age, PATIENCE,
                () -> "tp:fade's particle lives two seconds and never reached " + age + " of them.");
            Faded faded = context.computeOnClient(client ->
                new Faded(fade.age(), Born.drawn(fade.particle(), Worlds.camera(client))));
            float at = faded.age();
            float along = at / FADE_LIFETIME;

            Assert.near(faded.quad().size(), chain(at), 1e-4,
                "tp:fade's size at " + at + " seconds, its bezier chain read at the age itself");
            int wanted = Math.round(bezier(at / 2) * 255) << 16
                | Math.round(catmullRom(along) * 255) << 8
                | 0xFF
                | Math.round(linear(along) * 255) << 24;
            assertColour(faded.quad().colour(), wanted, "tp:fade's colour at " + at + " seconds, its red a"
                + " bezier, its green a catmull-rom and its alpha a linear curve");
        }
    }

    private record Faded(float age, Born.Quad quad) {
    }

    /** Three nodes evenly spread from the start of the particle's life to its end. */
    private static float linear(float along) {
        float[] nodes = {1.0f, 0.8f, 0.2f};
        float step = Math.min(along, 1f) * (nodes.length - 1);
        int from = Math.min((int) step, nodes.length - 2);
        return nodes[from] + (nodes[from + 1] - nodes[from]) * (step - from);
    }

    private static float bezier(float along) {
        float rest = 1 - along;
        return rest * rest * rest * 0.1f + 3 * rest * rest * along * 0.9f + 3 * rest * along * along * 0.2f
            + along * along * along * 1.0f;
    }

    /** Five nodes, so two segments run through the middle three with the outer two setting their slopes. */
    private static float catmullRom(float along) {
        float[] nodes = {0.0f, 0.2f, 0.6f, 0.8f, 1.0f};
        float step = along * 2;
        int segment = Math.min((int) step, 1);
        float t = step - segment;
        float before = nodes[segment];
        float from = nodes[segment + 1];
        float to = nodes[segment + 2];
        float after = nodes[segment + 3];
        return 0.5f * (2 * from + (to - before) * t + (2 * before - 5 * from + 4 * to - after) * t * t
            + (3 * from - before - 3 * to + after) * t * t * t);
    }

    /** Knots at 0, 1 and 2 seconds with values 0.05, 0.2 and 0.3 and slopes 0, 0.1 and -0.1 a second. */
    private static float chain(float seconds) {
        float[][] knots = {{0.05f, 0f}, {0.2f, 0.1f}, {0.3f, -0.1f}};
        int segment = Math.min((int) seconds, 1);
        float t = seconds - segment;
        float[] from = knots[segment];
        float[] to = knots[segment + 1];
        return (2 * t * t * t - 3 * t * t + 1) * from[0] + (t * t * t - 2 * t * t + t) * from[1]
            + (-2 * t * t * t + 3 * t * t) * to[0] + (t * t * t - t * t) * to[1];
    }

    /**
     * Java's own `/particle` reads the effect as the particle type it is registered as, and makes the
     * one particle Java makes of any type rather than the effect's emitter.
     */
    private static void javas(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("execute as @p at @s run particle tp:burst ~ ~1 ~3");
        Worlds.waitForClient(context, client -> !Born.of("tp:burst").isEmpty(), PATIENCE,
            () -> "Java's /particle tp:burst made no particle at all.");
        context.waitTicks(5);
        int made = context.computeOnClient(client -> Born.of("tp:burst").size());
        Assert.that(made == 1, "Java's /particle tp:burst made " + made + " particles rather than Java's one.");
    }

    private static void burst(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:burst ~ ~1 ~3");
        Worlds.waitForClient(context, client -> Born.of("tp:burst").size() >= BURST_COUNT, PATIENCE,
            () -> "tp:burst emits " + BURST_COUNT + " particles at once, and " + Born.of("tp:burst").size()
                + " were made.");
        context.waitTicks(2);
        List<Born.Particle> burst = Born.of("tp:burst");
        Assert.that(burst.size() == BURST_COUNT, "tp:burst emits its particles once, and " + burst.size()
            + " were made.");

        double floor = burst.stream().mapToDouble(born -> born.at().y).min().orElseThrow();
        for (Born.Particle born : burst) {
            Assert.near(born.velocity().length(), BURST_SPEED, SPEED_TOLERANCE,
                "the speed tp:burst's particle_initial_speed of 3 starts a particle at, in blocks a tick");
            Assert.that(born.lifetime() == BURST_LIFETIME, "tp:burst's particles live 0.9 seconds, and one was"
                + " given " + born.lifetime() + " ticks.");
            Assert.near(born.at().y, floor, 1e-6, "the height every tp:burst particle starts at, a point emitter's");
        }
        Assert.near(floor - Math.floor(floor), BURST_OFFSET, 1e-3,
            "how far above the block it was started at tp:burst puts its particles");

        Born.Particle first = burst.get(0);
        Born.Quad quad = context.computeOnClient(client ->
            Born.drawn(first.particle(), Worlds.camera(client)));
        Quaternionf facing = context.computeOnClient(client -> new Quaternionf(Worlds.camera(client).rotation()));
        Assert.near(quad.size(), BURST_SIZE, 1e-4, "the size a tp:burst particle is drawn at");
        Assert.that(quad.rotation().equals(facing, 1e-4f), "tp:burst faces the camera with lookat_xyz, and was"
            + " turned " + quad.rotation() + " against the camera's " + facing + ".");
        assertColour(quad.colour(), BURST_TINT, "tp:burst's tint");
    }

    private static void trail(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:ember_trail ~ ~1 ~3");
        Worlds.waitForClient(context, client -> Born.of("tp:ember_trail").size() >= 3, PATIENCE,
            () -> "tp:ember_trail emits twenty particles a second and none were made.");

        Born.Particle first = Born.of("tp:ember_trail").get(0);
        Assert.that(first.lifetime() == TRAIL_LIFETIME, "tp:ember_trail's particles live 1.2 seconds, and one was"
            + " given " + first.lifetime() + " ticks.");

        context.waitTicks(4);
        float progress = context.computeOnClient(client -> first.progress());
        Assert.that(progress > 0 && progress < TRAIL_LATER_AT, "the trail particle was asked about at "
            + progress + " of its life, outside its gradient's first span.");
        Born.Quad quad = context.computeOnClient(client ->
            Born.drawn(first.particle(), Worlds.camera(client)));
        Assert.near(quad.rotation().x, 0, 1e-4, "the pitch of a tp:ember_trail particle, which rotate_y keeps upright");
        Assert.near(quad.rotation().z, 0, 1e-4, "the roll of a tp:ember_trail particle, which rotate_y keeps upright");

        float share = progress / TRAIL_LATER_AT;
        int expected = 0;
        for (int channel = 0; channel < 4; channel++) {
            float value = TRAIL_BIRTH[channel] + (TRAIL_LATER[channel] - TRAIL_BIRTH[channel]) * share;
            int shift = channel == 3 ? 24 : 16 - channel * 8;
            expected |= Math.round(value * 255) << shift;
        }
        assertColour(quad.colour(), expected, "tp:ember_trail's colour at " + progress + " of its life,"
            + " between its gradient's first two stops");

        Worlds.waitForClient(context, client -> Born.of("tp:burst").size() >= 2 * BURST_COUNT, PATIENCE,
            () -> "tp:ember_trail starts tp:burst as it is created and again two seconds in, from its own"
                + " timeline, and " + Born.of("tp:burst").size() + " burst particles were made.");
    }

    /**
     * `tp:sized` sets `variable.size` to a half in its emitter's `creation_expression` and sizes its
     * billboard by it, so its particle reads the emitter's variables.
     */
    private static void scoped(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:sized ~ ~1 ~3");
        Worlds.waitForClient(context, client -> !Born.of("tp:sized").isEmpty(), PATIENCE,
            () -> "tp:sized emits one particle at once and none was made.");
        Born.Particle sized = Born.of("tp:sized").get(0);
        float size = context.computeOnClient(client -> Born.drawn(sized.particle(), Worlds.camera(client)).size());
        Assert.near(size, 0.5f, 1e-4, "the size tp:sized's particle reads from the variable its emitter set");
    }

    /**
     * `tp:shared`'s emitter sets `variable.size` to a tenth as it is created and grows it by a fifth
     * of a block a second in its `per_update_expression`, and its four particles size themselves by
     * it. A particle reads its emitter's variables as they stand, so a second after their birth all
     * four are as large as the emitter has grown it. Each is tinted red by its own
     * `variable.particle_random_1`, which it writes into the map the four share before it paints.
     */
    private static void shared(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:shared ~ ~1 ~3");
        Worlds.waitForClient(context, client -> Born.of("tp:shared").size() >= 4, PATIENCE,
            () -> "tp:shared emits four particles at once and made " + Born.of("tp:shared").size() + ".");
        Born.Particle first = Born.of("tp:shared").get(0);
        Worlds.waitForClient(context, client -> first.age() >= 1f, PATIENCE,
            () -> "tp:shared's particles live 2.5 seconds and never reached one of them.");

        List<Born.Quad> quads = context.computeOnClient(client -> Born.of("tp:shared").stream()
            .map(born -> Born.drawn(born.particle(), Worlds.camera(client))).toList());
        for (Born.Quad quad : quads) {
            Assert.that(quad.size() >= 0.29f && quad.size() <= 0.33f, "a tp:shared particle a second old"
                + " is sized " + quad.size() + " by variable.size, which its emitter has grown to about 0.31"
                + " since the particle was born at 0.11.");
        }
        long reds = quads.stream().map(quad -> quad.colour() >>> 16 & 0xFF).distinct().count();
        Assert.that(reds >= 2, "each tp:shared particle is reddened by its own particle_random_1, and the four"
            + " carry " + reds + " red.");
        context.runOnClient(client -> AddonEmitters.clear());
    }

    /**
     * `tp:relooped` loops for `variable.next` seconds, 0.32 at first, and its `per_update_expression`
     * sets that variable to a whole second once the emitter age reaches 0.32. The per-update runs
     * before the loop that ended starts again, so the second loop and every one after it lasts a
     * second, and its particles, sized by `variable.emitter_lifetime`, read a tenth of a block.
     */
    private static void relooped(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:relooped ~ ~1 ~3");
        Worlds.waitForClient(context, client -> Born.of("tp:relooped").size() >= 12, PATIENCE,
            () -> "tp:relooped makes ten particles a second and made " + Born.of("tp:relooped").size() + ".");

        List<Born.Quad> quads = context.computeOnClient(client -> Born.of("tp:relooped").stream()
            .map(born -> Born.drawn(born.particle(), Worlds.camera(client))).toList());
        for (Born.Quad quad : quads) {
            Assert.near(quad.size(), 0.1f, 1e-4, "the size of a tp:relooped particle, a tenth of the"
                + " second its emitter's later loops last because its per-update runs before a loop starts");
        }
        context.runOnClient(client -> AddonEmitters.clear());
    }

    /**
     * `tp:looped` loops for a random 0.4 to 0.6 seconds at a time and never rests. Its particles are
     * sized by `variable.emitter_age` and reddened by `variable.emitter_random_1`, which they read as
     * the emitter's current loop holds them, so no particle grows past the longest loop and the loops
     * do not all share one red.
     *
     * `tp:pulse` bursts two particles at the start of every quarter second loop, with no rest
     * between loops.
     */
    private static void looped(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:looped ~ ~1 ~3");
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:pulse ~1 ~1 ~3");
        Worlds.waitForClient(context, client -> Born.of("tp:looped").size() >= 20, PATIENCE,
            () -> "tp:looped makes ten particles a second and made " + Born.of("tp:looped").size() + ".");
        List<Born.Quad> quads = context.computeOnClient(client -> Born.of("tp:looped").stream()
            .map(born -> Born.drawn(born.particle(), Worlds.camera(client))).toList());
        for (Born.Quad quad : quads) {
            float emitterAge = (quad.size() - 0.01f) / 0.1f;
            Assert.that(emitterAge <= 0.65f, "tp:looped's particle was born at an emitter age of " + emitterAge
                + ", past the longest loop of 0.6 seconds.");
        }
        long reds = quads.stream().map(quad -> quad.colour() >>> 16 & 0xFF).distinct().count();
        Assert.that(reds >= 2, "tp:looped rolls its emitter randoms again every loop, and its particles"
            + " over three loops carry " + reds + " red.");

        int pulses = context.computeOnClient(client -> Born.of("tp:pulse").size());
        Assert.that(pulses >= 6, "tp:pulse bursts two particles every quarter second loop, and made " + pulses
            + " in two seconds.");
        context.runOnClient(client -> AddonEmitters.clear());
    }

    /**
     * An emitter's tick in Bedrock's order, each effect placing its particles where a wrong order
     * would not.
     *
     * `tp:toggled` flips `variable.on` in its `per_update_expression` and is active while it is set.
     * Activation reads it before the flip and the particles are placed after it, so all stand at no
     * offset. `tp:expiring` counts its ticks there and expires at the third, which its expiration
     * reads that same tick. `tp:momentary`'s active time is nothing, and its first tick is active.
     * `tp:lapped` loops every 0.22 seconds, placed by its emitter age: the tick the age passes the
     * active time makes nothing and resets the age, so every loop makes the same four heights.
     * `tp:endless` states no lifetime, so it is active for 1,000,000 seconds.
     */
    private static void ordered(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        double start = context.computeOnClient(client -> client.player.getY()) + 1;
        for (String effect : List.of("toggled", "expiring", "momentary", "lapped", "endless")) {
            world.getServer().runCommand("bedrock execute as @p at @s run particle tp:" + effect + " ~ ~1 ~3");
        }
        Worlds.waitForClient(context, client -> Born.of("tp:endless").size() >= 30, PATIENCE,
            () -> "tp:endless states no lifetime and makes twenty particles a second, and stopped after "
                + Born.of("tp:endless").size() + ".");

        Set<Double> toggled = heights("tp:toggled", start);
        Assert.that(toggled.equals(Set.of(0.0)), "tp:toggled is active by the variable its last per-update set"
            + " and placed by this one's, and its particles stand at " + toggled);
        Assert.that(Born.of("tp:expiring").size() == 2, "tp:expiring expires on its third tick, before that"
            + " tick's particle, and made " + Born.of("tp:expiring").size() + " rather than 2.");
        Assert.that(Born.of("tp:momentary").size() == 3, "tp:momentary bursts three particles on its first tick"
            + " and made " + Born.of("tp:momentary").size() + ".");
        Assert.that(heights("tp:lapped", start).equals(Set.of(0.5, 1.0, 1.5, 2.0)), "tp:lapped resets its age as"
            + " each loop starts, and its particles stand at " + heights("tp:lapped", start));
        Assert.that(heights("tp:endless", start).equals(Set.of(1.0)), "tp:endless reads an emitter_lifetime of"
            + " 1,000,000 and placed its particles at " + heights("tp:endless", start));
        context.runOnClient(client -> AddonEmitters.clear());
    }

    /**
     * An emitter's loop, first update and steady rate as Bedrock runs them, each effect counting its
     * updates in `variable.n` or placing its particles by what it read.
     *
     * `tp:paced` loops every tenth of a second, two updates: its age reaches the active time on the
     * second, which is still active, and the loop starts again there, so every update makes a
     * particle. `tp:heralded` raises its creation event after its first particle, which therefore
     * reads the event's variable unset. `tp:primed` starts its first loop before its
     * `creation_expression`, so that loop reads the default active time of a tenth. `tp:sluggish`
     * reads a rate of five on its first update and again only after an update made particles, so its
     * first particle comes on the fourth update, though its rate is forty from the second.
     */
    private static void cadence(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        double start = context.computeOnClient(client -> client.player.getY()) + 1;
        for (String effect : List.of("paced", "heralded", "primed", "sluggish")) {
            world.getServer().runCommand("bedrock execute as @p at @s run particle tp:" + effect + " ~ ~1 ~3");
        }
        Worlds.waitForClient(context, client -> Born.of("tp:paced").size() >= 8, PATIENCE,
            () -> "tp:paced makes a particle every update and made " + Born.of("tp:paced").size() + ".");

        Set<Double> paced = heights("tp:paced", start).stream().filter(height -> height <= 3.0)
            .collect(Collectors.toSet());
        Assert.that(paced.equals(Set.of(0.5, 1.0, 1.5, 2.0, 2.5, 3.0)), "tp:paced starts a loop on the update"
            + " its age reaches the active time, and its first six updates placed particles at " + paced);
        Assert.that(heights("tp:heralded", start).equals(Set.of(0.0)), "tp:heralded raises its creation event"
            + " after its first particle, which stands at " + heights("tp:heralded", start));
        Assert.that(heights("tp:primed", start).contains(0.1), "tp:primed's first loop starts before its"
            + " creation_expression and lasts a tenth, and its particles stand at " + heights("tp:primed", start));
        double first = heights("tp:sluggish", start).stream().mapToDouble(Double::doubleValue).min().orElse(-1);
        Assert.that(first == 2.0, "tp:sluggish reads its rate again only after an update made particles, so"
            + " its first particle comes on the fourth update, at 2.0, and came at " + first);
        context.runOnClient(client -> AddonEmitters.clear());
    }

    /** An emitter moves on only while Java's particles do, so `tp:endless` makes nothing under `/tick freeze`. */
    private static void frozen(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("tick freeze");
        Worlds.waitForClient(context, client -> !client.level.tickRateManager().runsNormally(), PATIENCE,
            () -> "the client never saw the level frozen.");
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:endless ~ ~1 ~3");
        context.waitTicks(20);
        int made = context.computeOnClient(client -> Born.of("tp:endless").size());
        world.getServer().runCommand("tick unfreeze");
        Assert.that(made == 0, "tp:endless made " + made + " particles in a second while the level was frozen.");
        Worlds.waitForClient(context, client -> !Born.of("tp:endless").isEmpty(), PATIENCE,
            () -> "tp:endless made nothing once the level ran again.");
        context.runOnClient(client -> AddonEmitters.clear());
    }

    /** The heights over `start` an effect's particles were made at, to a hundredth of a block. */
    private static Set<Double> heights(String effect, double start) {
        return Born.of(effect).stream().map(born -> Math.round((born.at().y - start) * 100) / 100.0)
            .collect(Collectors.toSet());
    }

    /**
     * `tp:capped` makes twenty particles a second, each living a tenth of a second, and allows five
     * alive at once, so it keeps making them for as long as it runs.
     */
    private static void capped(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:capped ~ ~1 ~3");
        Worlds.waitForClient(context, client -> Born.of("tp:capped").size() >= 30, PATIENCE,
            () -> "tp:capped keeps at most five particles alive at once, each living a tenth of a second,"
                + " and stopped after " + Born.of("tp:capped").size() + ".");
        context.runOnClient(client -> AddonEmitters.clear());
    }

    /** `tp:settle`'s particle collides only once `variable.particle_age` is past a fifth of a second. */
    private static void settling(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:settle ~ ~1 ~3");
        Worlds.waitForClient(context, client -> !Born.of("tp:settle").isEmpty(), PATIENCE,
            () -> "tp:settle emits one particle at once and none was made.");
        Born.Particle settle = Born.of("tp:settle").get(0);
        boolean early = context.computeOnClient(client -> settle.age() < 0.2f && !settle.collides());
        Assert.that(early, "tp:settle's particle collided before its collision turned on at 0.2 seconds.");
        Worlds.waitForClient(context, client -> settle.age() >= 0.3f, PATIENCE,
            () -> "tp:settle's particle lives a second and never reached 0.3 of it.");
        Assert.that(context.computeOnClient(client -> settle.collides()),
            "tp:settle's collision is evaluated every frame and was still off at 0.3 seconds.");
    }

    /**
     * `tp:flare`'s clip starts three effects. `tp:puff` has a `pre_effect_script` setting
     * `variable.burst` to three, which the effect's instant rate reads, so the script runs in the
     * emitter. `tp:wake` and `tp:wake_loose` both start at the `tip` locator while the clip lifts the
     * body two blocks over a second: the wake is bound and rises with the locator and follows the
     * flare when it is moved, and the loose one is not bound and stays where it started. The wake
     * starts `tp:wake_child` as it is created through an `emitter_bound` event, which binds the child to
     * the same locator. `tp:fling` takes on the rising locator's velocity, and `tp:tether`'s particles
     * move in the flare's space, so they follow it when it is moved. `tp:sire` and `tp:drift` raise
     * events from their particles, which {@link #raised} reads.
     *
     * The flare is drawn at thirty frames a second, the rate Java falls to after a minute with no
     * input, so the last frame before each tick lands at a different moment of it from one tick to
     * the next.
     */
    private static void flare(ClientGameTestContext context, TestSingleplayerContext world) {
        int framerate = context.computeOnClient(client -> client.options.framerateLimit().get());
        context.runOnClient(client -> client.options.framerateLimit().set(30));
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("execute as @p at @s run summon tp:flare ~ ~ ~3");
        Worlds.waitForClient(context, client -> Born.of("tp:puff").size() >= 3, PATIENCE,
            () -> "tp:flare's clip starts tp:puff with a pre_effect_script asking for three particles, and "
                + Born.of("tp:puff").size() + " were made.");
        context.waitTicks(5);
        int puffs = context.computeOnClient(client -> Born.of("tp:puff").size());
        Assert.that(puffs == 3, "tp:puff bursts the three particles its pre_effect_script asked for once, and made "
            + puffs + ".");

        Worlds.waitForClient(context, client -> Born.of("tp:wake").size() >= 12, PATIENCE,
            () -> "tp:wake makes ten particles a second and made " + Born.of("tp:wake").size() + ".");
        double rise = context.computeOnClient(client -> riseFrom(Born.of("tp:wake_loose"), Born.of("tp:wake")));
        Assert.that(rise > 1.5, "tp:wake follows its locator as the clip lifts it two blocks, and its particles"
            + " rose " + rise + " blocks over where tp:wake_loose was left as both started.");
        double childRise = context.computeOnClient(client ->
            riseFrom(Born.of("tp:wake_loose"), Born.of("tp:wake_child")));
        Assert.that(childRise > 1.5, "tp:wake_child is started by tp:wake as emitter_bound, so it follows the"
            + " same locator as the clip lifts it two blocks, and its particles rose " + childRise
            + " blocks over where tp:wake_loose was left as both started.");
        List<Double> rising = context.computeOnClient(client -> Born.of("tp:fling").stream()
            .map(born -> born.velocity().y).filter(speed -> speed > 0.01).sorted().toList());
        context.runOnClient(client -> client.options.framerateLimit().set(framerate));
        double flung = rising.isEmpty() ? 0 : rising.get(rising.size() / 2);
        Assert.that(Math.abs(flung - 0.1) < 0.01, "tp:fling takes on its emitter's velocity as the clip lifts the tip"
            + " two blocks a second, and its particles rose at a median of " + flung * 20 + " blocks a second.");

        AddonEntity flare = Entities.waitForClient(context, "tp:flare");
        raised(context, flare);
        double from = context.computeOnClient(client -> flare.getX());
        int tethers = context.computeOnClient(client -> Born.of("tp:tether").size());
        world.getServer().runCommand("execute as @e[type=tp:flare] at @s run tp @s ~6 ~ ~");
        Worlds.waitForClient(context, client -> flare.getX() > from + 5.9, PATIENCE,
            () -> "tp:flare was moved six blocks and the client never saw it arrive.");
        context.waitTicks(3);
        int wakes = context.computeOnClient(client -> Born.of("tp:wake").size());
        int looses = context.computeOnClient(client -> Born.of("tp:wake_loose").size());
        int heirs = context.computeOnClient(client -> Born.of("tp:heir").size());
        context.waitTicks(6);
        double to = context.computeOnClient(client -> flare.getX());
        List<Born.Particle> moved = context.computeOnClient(client ->
            Born.of("tp:wake").subList(wakes, Born.of("tp:wake").size()));
        List<Born.Particle> stayed = context.computeOnClient(client ->
            Born.of("tp:wake_loose").subList(looses, Born.of("tp:wake_loose").size()));
        Assert.that(!moved.isEmpty() && moved.stream().allMatch(born -> Math.abs(born.at().x - to) < 1),
            "tp:wake is bound to the flare and was born away from it after it moved.");
        Assert.that(!stayed.isEmpty() && stayed.stream().allMatch(born -> Math.abs(born.at().x - from) < 1),
            "tp:wake_loose is not bound to the flare and followed it when it moved.");
        List<Born.Particle> inherited = context.computeOnClient(client ->
            Born.of("tp:heir").subList(heirs, Born.of("tp:heir").size()));
        Assert.that(!inherited.isEmpty() && inherited.stream().allMatch(born -> Math.abs(born.at().x - to) < 1),
            "tp:heir is started as emitter_bound by a particle of tp:sire, which is bound to the flare's tip, so it"
                + " is bound to the flare and its locator after tp:sire is gone, and it was born away from the"
                + " flare after the flare moved.");
        List<Born.Particle> carried = context.computeOnClient(client -> Born.of("tp:tether").subList(0, tethers));
        Assert.that(!carried.isEmpty() && carried.stream().allMatch(born ->
                Math.abs(born.particle().getBoundingBox().getCenter().x - to) < 1.5),
            "tp:tether moves in the flare's space and its particles were left behind when the flare moved.");
        turned(context, world, flare);
        world.getServer().runCommand("kill @e[type=tp:flare]");
        context.runOnClient(client -> AddonEmitters.clear());
    }

    /**
     * What the events of an emitter and its particles start, read from the Bedrock client 1.26.65.1.
     *
     * `tp:sire` makes one particle rising a block a second, at the flare's tip. The particle raises
     * `spark` twice, a `particle_with_velocity` event of `tp:spark` whose `pre_effect_expression`
     * counts in `variable.n`: each makes one particle of the five `tp:spark` would burst, moving at the
     * raising particle's velocity, and both come from one emitter of `tp:spark`, whose count both
     * particles read as two. Its `heir` event starts `tp:brood` as an `emitter` whose
     * `pre_effect_expression` asks for its three particles, which runs on the new emitter. The emitter
     * of `tp:sire` raises `climb` from its own timeline while the clip lifts the tip, and the
     * `tp:climb` particle takes the emitter's velocity of two blocks a second up.
     *
     * `tp:drift` keeps its particle in the flare's space and sends it sideways five blocks a second.
     * Its `emitter` event at 0.425 seconds starts `tp:drift_mark` at the emitter's place, not the
     * particle's, two blocks away by then.
     */
    private static void raised(ClientGameTestContext context, AddonEntity flare) {
        Worlds.waitForClient(context, client -> Born.of("tp:spark").size() >= 2 && Born.of("tp:brood").size() >= 3
                && !Born.of("tp:climb").isEmpty() && !Born.of("tp:drift_mark").isEmpty(), PATIENCE,
            () -> "tp:sire's and tp:drift's events made " + Born.of("tp:spark").size() + " tp:spark, "
                + Born.of("tp:brood").size() + " tp:brood, " + Born.of("tp:climb").size() + " tp:climb and "
                + Born.of("tp:drift_mark").size() + " tp:drift_mark particles.");
        context.waitTicks(5);

        List<Born.Particle> sparks = context.computeOnClient(client -> Born.of("tp:spark"));
        Assert.that(sparks.size() == 2, "each of tp:sire's two spark events makes one particle, and they made "
            + sparks.size() + ".");
        List<Float> sizes = context.computeOnClient(client -> sparks.stream()
            .map(born -> Born.drawn(born.particle(), Worlds.camera(client)).size()).toList());
        sizes.forEach(size -> Assert.near(size, 0.2f, 1e-4, "a tp:spark's size, a tenth of the count of two the"
            + " two pre_effect_expressions made in the one emitter both sparks come from and share variables with"));
        sparks.forEach(born -> Assert.near(born.velocity().y, 0.05, SPEED_TOLERANCE,
            "the speed a tp:spark particle starts with, tp:sire's particle's block a second in blocks a tick"));

        int broods = context.computeOnClient(client -> Born.of("tp:brood").size());
        Assert.that(broods == 3, "tp:brood's pre_effect_expression asks the new emitter for three particles, and it"
            + " made " + broods + ".");

        List<Born.Particle> climbs = context.computeOnClient(client -> Born.of("tp:climb"));
        Assert.that(climbs.size() == 1, "tp:sire's climb event makes one tp:climb particle, and made "
            + climbs.size() + ".");
        double climb = climbs.get(0).velocity().y;
        Assert.that(Math.abs(climb - 0.1) < 0.03, "tp:climb takes on tp:sire's velocity as the clip lifts the tip two"
            + " blocks a second, and it rose " + climb * 20 + " blocks a second.");

        Vec3 mark = context.computeOnClient(client -> Born.of("tp:drift_mark").get(0).at());
        Vec3 feet = context.computeOnClient(client -> flare.position());
        double across = Math.hypot(mark.x - feet.x, mark.z - feet.z);
        Assert.that(across < 1, "tp:drift_mark starts at tp:drift's emitter, which stands at the flare's tip, and it"
            + " started " + across + " blocks across from the flare.");
    }

    /**
     * An emitter in the space of an entity that is no mob turns with that entity's own yaw, taken the
     * short way round between its last two ticks: a minecart turned from 350 degrees to 10 faces 0 at
     * half a tick, which turns the frame half a circle.
     */
    private static void mobless(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("execute as @p at @s run summon minecart ~ ~ ~3");
        Worlds.waitForClient(context, client -> carts(client).findAny().isPresent(), PATIENCE,
            () -> "the client never saw the summoned minecart.");
        Vector3f forward = context.computeOnClient(client -> {
            Entity cart = carts(client).findFirst().orElseThrow();
            cart.yRotO = 350f;
            cart.setYRot(10f);
            AddonEmitters.Anchor at = AddonEmitters.Anchor.at(cart.position());
            return new AddonEmitters.Space(() -> at, cart, true).frame(at, 0.5f).transform(new Vector3f(0, 0, 1));
        });
        world.getServer().runCommand("kill @e[type=minecart]");
        Assert.that(forward.dot(new Vector3f(0, 0, -1)) > 0.9999f, "an emitter in a minecart's space turns by the"
            + " minecart's yaw at half a tick, 0 between 350 and 10, and its Z faced " + forward + ".");
    }

    /**
     * An effect an animation starts unbound and at no locator starts where the entity stood at its
     * last tick, read from the Bedrock client 1.26.65.1. A gaze the server teleports half a block
     * each tick stands half a block from where it stood a tick before. A bound effect started in the
     * same moment stands where the gaze is at each update, so its first particle is born further on.
     */
    private static void leftBehind(ClientGameTestContext context, TestSingleplayerContext world) {
        Entities.discardAll(context, world.getServer(), "tp:gaze");
        context.runOnClient(client -> {
            AddonEmitters.clear();
            Born.clear();
        });
        world.getServer().runCommand("execute as @p at @s rotated ~ 0 run summon tp:gaze ^-3 ^ ^4");
        AddonEntity gaze = Entities.waitForClient(context, "tp:gaze");
        for (int tick = 0; tick < LEFT_BEHIND_TICKS; tick++) {
            world.getServer().runCommand("execute as @e[type=tp:gaze] at @s run tp @s ~" + LEFT_BEHIND_STEP + " ~ ~");
            context.waitTick();
        }

        double[] stood = context.computeOnClient(client -> {
            AnimationPlayer.EffectSink effects = ScriptClock.of(gaze).effects();
            effects.particle("tp:wake_loose", null, List.of(), false);
            effects.particle("tp:wake_child", null, List.of(), true);
            return new double[] {gaze.xo, gaze.getX()};
        });
        Worlds.waitForClient(context, client -> !Born.of("tp:wake_loose").isEmpty()
                && !Born.of("tp:wake_child").isEmpty(), PATIENCE,
            () -> "the two effects started on the gaze made no particle.");
        double loose = context.computeOnClient(client -> Born.of("tp:wake_loose").get(0).at().x);
        double bound = context.computeOnClient(client -> Born.of("tp:wake_child").get(0).at().x);
        world.getServer().runCommand("kill @e[type=tp:gaze]");
        context.runOnClient(client -> AddonEmitters.clear());

        Assert.that(Math.abs(stood[1] - stood[0]) > 0.3, "a gaze teleported " + LEFT_BEHIND_STEP + " blocks a"
            + " tick stood " + (stood[1] - stood[0]) + " blocks from its last tick's place.");
        Assert.near(loose, stood[0], 1e-6, "the x an unbound effect at no locator starts at, the gaze's at its"
            + " last tick");
        Assert.that(bound > stood[1] - 1e-6, "a bound effect at no locator stands at the gaze as it moves on, at"
            + " or past " + stood[1] + ", and its first particle was born at " + bound + ".");
    }

    private static Stream<Entity> carts(Minecraft client) {
        return StreamSupport.stream(client.level.entitiesForRendering().spliterator(), false)
            .filter(entity -> "minecart".equals(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath()));
    }

    /**
     * `tp:tether`'s particles move in the flare's space, rotation included, so one standing beside the
     * flare is carried round it by as far as the flare's body turns.
     */
    private static void turned(ClientGameTestContext context, TestSingleplayerContext world, AddonEntity flare) {
        AddonParticle held = context.computeOnClient(client -> Born.of("tp:tether").getLast().particle());
        Vec3 before = context.computeOnClient(client -> held.getBoundingBox().getCenter().subtract(flare.position()));
        float yawBefore = context.computeOnClient(client -> flare.yBodyRot);
        world.getServer().runCommand("execute as @e[type=tp:flare] at @s run tp @s ~ ~ ~ ~90 ~");
        Worlds.waitForClient(context, client -> Math.abs(flare.getYRot() - yawBefore) > 89, PATIENCE,
            () -> "tp:flare was turned a quarter and the client never saw it turn.");
        // A teleport turns the entity and leaves its head and body to follow later, so they are turned with it.
        context.runOnClient(client -> {
            flare.setYHeadRot(flare.getYRot());
            flare.setYBodyRot(flare.getYRot());
        });
        context.waitTicks(10);
        Vec3 after = context.computeOnClient(client -> held.getBoundingBox().getCenter().subtract(flare.position()));
        float turn = context.computeOnClient(client -> flare.yBodyRot) - yawBefore;
        Assert.that(Math.abs(turn) > 30, "tp:flare was turned a quarter, and its body turned " + turn + " degrees.");

        double cos = Math.cos(Math.toRadians(turn));
        double sin = Math.sin(Math.toRadians(turn));
        Vec3 wanted = new Vec3(before.x * cos - before.z * sin, after.y, before.x * sin + before.z * cos);
        Assert.that(after.distanceTo(wanted) < 0.15, "tp:tether turns with the flare's body by " + turn
            + " degrees, from " + before + " to " + wanted + ", and its particle stood at " + after + ".");

        float yaw = context.computeOnClient(client -> flare.yBodyRot);
        Vector3f forward = new Vector3f((float) -Math.sin(Math.toRadians(yaw)), 0,
            (float) Math.cos(Math.toRadians(yaw)));
        Vector3f right = new Vector3f(-forward.z, 0, forward.x);
        framed(context, "tp:tether_plane_body", new Vector3f(forward).negate(), right,
            "lies in the XY plane of the flare's model turn, 180 degrees less its body's yaw, so it faces"
                + " the flare's back");
        framed(context, "tp:tether_plane_still", new Vector3f(0, 0, -1), new Vector3f(-1, 0, 0),
            "moves in the flare's space without its rotation, which turns the model frame half a circle"
                + " whatever the yaw, so it faces north");
        framed(context, "tp:tether_plane", new Vector3f(0, 1, 0), right,
            "stands at the tip locator of the spark bone, which the flare's clip turns 90 degrees about X, so"
                + " its XY plane takes the locator's orientation and faces up");
        framed(context, "tp:tether_plane_vane", right, new Vector3f(0, -1, 0),
            "stands at the vane locator of the same bone, which the geometry turns a further 90 degrees about"
                + " Y, so its XY plane faces the flare's right");
    }

    /** Asserts the last particle of an effect faces `normal` with its quad's X along `across`. */
    private static void framed(ClientGameTestContext context, String effect, Vector3f normal, Vector3f across,
        String what) {
        Born.Quad quad = context.computeOnClient(client -> Born.drawn(Born.of(effect).getLast().particle(),
            Worlds.camera(client)));
        Vector3f face = face(quad);
        Vector3f x = quad.rotation().transform(new Vector3f(1, 0, 0));
        Assert.that(face.dot(normal) > 0.999f && x.dot(across) > 0.999f, effect + " " + what + ", " + normal
            + " with its X along " + across + ", and it faces " + face + " with its X along " + x + ".");
    }

    /**
     * `tp:census` is tinted by its own counts: red is a tenth of its live particles and green a tenth
     * of its running emitters. Started twice, it runs two emitters of three particles each.
     */
    private static void census(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:census ~ ~ ~3");
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:census ~1 ~ ~3");
        Worlds.waitForClient(context, client -> Born.of("tp:census").size() >= 6, PATIENCE,
            () -> "tp:census was started twice with three particles each, and " + Born.of("tp:census").size()
                + " were made.");
        context.waitTicks(2);
        int colour = context.computeOnClient(client -> Born.drawn(Born.of("tp:census").get(0).particle(),
            Worlds.camera(client)).colour());
        Assert.near(colour >> 16 & 0xFF, 0.6 * 255, 2, "the red of tp:census, a tenth of its six particles");
        Assert.near(colour >> 8 & 0xFF, 0.2 * 255, 2, "the green of tp:census, a tenth of its two emitters");
        context.runOnClient(client -> AddonEmitters.clear());
    }

    /**
     * `tp:thud_soft` lands at about a block a second and `tp:thud_hard` at about ten. Both raise an event
     * starting `tp:thud_mark` on landing, with no `min_speed`, which is two blocks a second.
     */
    private static void thud(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:thud_soft ~ ~ ~3");
        Worlds.waitForClient(context, client -> !Born.of("tp:thud_soft").isEmpty(), PATIENCE,
            () -> "tp:thud_soft emits one particle at once and none was made.");
        context.waitTicks(20);
        int soft = context.computeOnClient(client -> Born.of("tp:thud_mark").size());
        Assert.that(soft == 0, "tp:thud_soft lands slower than two blocks a second and still raised its"
            + " collision event " + soft + " times.");

        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:thud_hard ~ ~ ~3");
        Worlds.waitForClient(context, client -> !Born.of("tp:thud_mark").isEmpty(), PATIENCE,
            () -> "tp:thud_hard lands at about ten blocks a second and never raised its collision event.");
    }

    /**
     * `tp:bounce` falls a block onto the ground with a `coefficient_of_restitution` of 0.8, so it
     * comes back up after every landing and lands again. A rebound keeps 0.8 of the landing speed,
     * so each apex stands at 0.64 of the one before it. Java stops a particle for good at its first
     * landing unless its `stoppedByCollision` is cleared, so three apexes in a row say it rebounds
     * by that share. Once the rebounds are too small to see the particle rests on the floor, and
     * Java would stop it there for good, so its slide along x in the fifth second says the clearing
     * runs.
     */
    private static void bounce(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:bounce ~ ~ ~3");
        Worlds.waitForClient(context, client -> !Born.of("tp:bounce").isEmpty(), PATIENCE,
            () -> "tp:bounce emits one particle at once and none was made.");
        Born.Particle bounce = context.computeOnClient(client -> Born.of("tp:bounce").get(0));

        List<Double> heights = new ArrayList<>();
        double lastSecondX = 0;
        for (int tick = 0; tick < 100; tick++) {
            context.waitTick();
            heights.add(context.computeOnClient(client -> bounce.particle().getBoundingBox().minY));
            if (tick == 79) {
                lastSecondX = context.computeOnClient(client -> bounce.particle().getBoundingBox().getCenter().x);
            }
        }
        double travelled = context.computeOnClient(client -> bounce.particle().getBoundingBox().getCenter().x)
            - lastSecondX;
        Assert.that(travelled > 1.5, "tp:bounce moves two blocks a second along x, and after the rebounds have"
            + " died away it still slides, and moved " + travelled + " blocks in its fifth second.");
        double floor = heights.stream().mapToDouble(Double::doubleValue).min().orElseThrow();
        List<Double> apexes = new ArrayList<>();
        apexes.add(heights.get(0) - floor);
        for (int tick = 1; tick < heights.size() - 1; tick++) {
            double height = heights.get(tick);
            if (height > heights.get(tick - 1) && height >= heights.get(tick + 1)) apexes.add(height - floor);
        }
        Assert.that(apexes.size() >= 3, "tp:bounce lands and rebounds again and again, and its apexes above the"
            + " floor were " + apexes + ".");
        for (int i = 1; i < 3; i++) {
            double ratio = apexes.get(i) / apexes.get(i - 1);
            Assert.that(ratio > 0.5 && ratio < 0.8, "tp:bounce rebounds to 0.64 of its last apex and apex " + i
                + " stood at " + ratio + " of apex " + (i - 1) + " in " + apexes + ".");
        }
    }

    /**
     * `tp:skid` drops a fifth of a block moving two blocks a second along x, and its `collision_drag`
     * of four takes four blocks a second off that speed for every second on the ground, so it slides
     * half a block further and stops dead.
     */
    private static void skid(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> Born.clear());
        world.getServer().runCommand("bedrock execute as @p at @s run particle tp:skid ~ ~ ~3");
        Worlds.waitForClient(context, client -> !Born.of("tp:skid").isEmpty(), PATIENCE,
            () -> "tp:skid emits one particle at once and none was made.");
        Born.Particle skid = context.computeOnClient(client -> Born.of("tp:skid").get(0));
        Worlds.waitForClient(context, client -> ((ParticleMotionAccessor) skid.particle()).mcaddon$xd() == 0,
            40, () -> "tp:skid's collision_drag slows it by a fixed four blocks a second each second and it"
                + " was still moving at " + ((ParticleMotionAccessor) skid.particle()).mcaddon$xd() * 20
                + " blocks a second.");
        double slid = context.computeOnClient(client -> skid.particle().getBoundingBox().getCenter().x - skid.at().x);
        Assert.that(slid > 0.6, "tp:skid falls a third of a block along x and slides half a block more,"
            + " and moved " + slid + " blocks.");
    }

    /**
     * How far over the unbound copy's particles the highest of the bound ones was born.
     *
     * Both start in one frame at one pose of the locator, and the unbound one stays there. Measured
     * from the bound effect's own first particle instead, the rise loses one to two ticks of the clip
     * to the steady rate, whose first particle comes on the second tick after the start, and how much
     * of a tick that is depends on where in a tick the starting frame lands.
     */
    private static double riseFrom(List<Born.Particle> left, List<Born.Particle> bound) {
        double start = left.stream().mapToDouble(born -> born.at().y).min().orElse(Double.NaN);
        return bound.stream().mapToDouble(born -> born.at().y).max().orElse(Double.NaN) - start;
    }

    /** Each of the four channels within one step of the colour asked for. */
    private static void assertColour(int found, int wanted, String what) {
        for (int shift = 0; shift < 32; shift += 8) {
            if (Math.abs((found >>> shift & 0xFF) - (wanted >>> shift & 0xFF)) > 1) {
                throw new AssertionError("Expected " + what + " to be " + Integer.toHexString(wanted)
                    + " and found " + Integer.toHexString(found) + ".");
            }
        }
    }
}
