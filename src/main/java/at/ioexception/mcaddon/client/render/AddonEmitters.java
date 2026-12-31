package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.molang.MolangEnvironment;
import at.ioexception.mcaddon.bedrock.molang.MolangExpression;
import at.ioexception.mcaddon.bedrock.molang.MolangValue;
import at.ioexception.mcaddon.bedrock.particle.EmitterLifetime;
import at.ioexception.mcaddon.bedrock.particle.EmitterRate;
import at.ioexception.mcaddon.bedrock.particle.ParticleCurve;
import at.ioexception.mcaddon.bedrock.particle.ParticleDefinition;
import at.ioexception.mcaddon.bedrock.particle.ParticleEvent;
import at.ioexception.mcaddon.convert.Names;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.AddonParticles;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * The effects currently running, each still deciding when to make its next particle.
 *
 * A Bedrock effect is an emitter rather than a single particle: it has a lifetime of its own and
 * makes particles at the rate the pack chose for as long as it is active. One firing of an effect
 * therefore starts an emitter here and the emitter keeps going until its own clock says otherwise.
 * An effect that emits everything at once still goes through here, and simply finishes in one tick.
 */
public final class AddonEmitters {
    /** The active time of an emitter whose lifetime states none. */
    private static final float UNSTATED_ACTIVE_TIME = 1_000_000f;

    /** The seconds an emitter moves on by in one update, which is one client tick. */
    private static final float UPDATE_SECONDS = 1f / 20f;

    /** The most particles an instant rate makes and a steady rate keeps alive. */
    private static final int MAXIMUM_PARTICLES = 1000;

    /** A running effect cannot outlive this, however its expressions behave. */
    private static final float MAXIMUM_SECONDS = 120f;

    /** How deep a chain of effects firing effects is followed before it is left alone. */
    private static final int MAXIMUM_DEPTH = 4;

    private static final List<Running> RUNNING = new ArrayList<>();

    /** Every particle an effect made that may still be alive, which `effect_particle_count` counts. */
    private static final List<AddonParticle> PARTICLES = new ArrayList<>();

    /** What ends an effect that started no emitter. */
    public static final Runnable NOTHING = () -> { };

    /** The emitter making a particle at this moment, whose variables the particle shares. */
    private static Running emitting;

    private AddonEmitters() {
    }

    /**
     * The frame an emitter's particles move in when its `emitter_local_space` puts them in the
     * entity's space: they keep their place relative to the anchor as it moves and, when `turns`,
     * as the entity turns.
     */
    public record Space(Supplier<Anchor> anchor, Entity entity, boolean turns) {
        /** The way the entity faces, which is the way its drawn model is turned. */
        public float yaw() {
            return entity instanceof LivingEntity living ? living.yBodyRot : entity.getYRot();
        }

        /**
         * The emitter's transform, read from the Bedrock client 1.26.65.1: the whole orientation of
         * the locator the emitter stands at, whatever `turns` says, else the entity's model turn of
         * 180 degrees less its yaw about the vertical, the yaw taken as nothing unless `turns`. The
         * yaw is a mob's body yaw and any other entity's own, each taken the short way round between
         * its last two ticks at the frame's partial tick.
         */
        public Quaternionf frame(Anchor at, float partialTick) {
            if (at.turn() != null) return new Quaternionf(at.turn());

            float yaw = !turns ? 0f : entity instanceof LivingEntity living
                ? Mth.rotLerp(partialTick, living.yBodyRotO, living.yBodyRot)
                : Mth.rotLerp(partialTick, entity.yRotO, entity.getYRot());
            return new Quaternionf().rotationY((float) Math.toRadians(180f - yaw));
        }
    }

    /**
     * Where an emitter stands: the place it is bound to, the offset of the locator it hangs off, the
     * moment of the entity's pose that offset was read from, in ticks of the entity's life, and the
     * locator's orientation in the world, null where the emitter stands at no locator.
     *
     * The place moves once a tick. The locator moves with the pose, which is drawn at whatever
     * moment the last frame landed on, so the ticks between two poses vary with the frame rate.
     */
    public record Anchor(Vec3 place, Vec3 offset, float posedAt, Quaternionfc turn) {
        public static Anchor at(Vec3 place) {
            return new Anchor(place, Vec3.ZERO, 0f, null);
        }

        /**
         * An emitter at a locator, from the matrix the drawn model places the locator with in the
         * world. That matrix draws Bedrock's Y down with X mirrored, a half turn about Z, which is
         * taken back off so the turn is the one Bedrock's own model frame gives the locator, and
         * each axis is cut to unit length, so no scale of the entity or its bones turns it.
         */
        public static Anchor atLocator(Vec3 place, Matrix4fc world, float posedAt) {
            Vector3f offset = world.getTranslation(new Vector3f());
            Quaternionf turn = new Matrix4f(world).scale(-1f, -1f, 1f).normalize3x3()
                .getUnnormalizedRotation(new Quaternionf());
            return new Anchor(place, new Vec3(offset.x(), offset.y(), offset.z()), posedAt, turn);
        }

        public Vec3 position() {
            return place.add(offset);
        }

        /**
         * How far the emitter moved since `before`, in blocks a tick: the place's own step and the
         * locator's movement spread over the ticks between the two poses. A locator whose pose did
         * not move counts its offset's change as one tick's.
         */
        Vec3 velocitySince(Anchor before) {
            float ticks = posedAt - before.posedAt;
            Vec3 swung = offset.subtract(before.offset).scale(ticks > 0 ? 1 / ticks : 1);
            return place.subtract(before.place).add(swung);
        }
    }

    /** The emitter a particle was made by, which the particle's events are raised through. */
    public sealed interface Emitter permits Running {
    }

    /** One effect in flight, at a place or following something. */
    private static final class Running implements Emitter {
        private final ParticleDefinition definition;
        private final SimpleParticleType type;
        private final MolangEnvironment environment = new MolangEnvironment();
        private final MolangEnvironment.Queries queries;

        /**
         * The emitter of each effect this one's `particle` and `particle_with_velocity` events name,
         * made the first time an event names it and kept for every later one. It is never advanced:
         * it only makes the particles the events ask for.
         */
        private final Map<String, Running> children = new HashMap<>();

        /** Null for an effect standing still, which is how a one-off burst is left behind. */
        private final Entity following;

        /** The entity's space its particles move in, or null where they move in the world's. */
        private final Space space;

        /** Where the emitter stands at this moment, which moves with the entity or locator it is bound to. */
        private final Supplier<Anchor> anchor;
        private final int depth;

        /** Seconds since the emitter started, and since its current loop started. */
        private float lived;
        private float age;

        /** How long this loop makes particles and then rests, evaluated as the loop starts. */
        private float awake;
        private float asleep;

        /** Seconds a steady rate has spawned for and not yet made a whole particle of. */
        private float accumulated;

        /** The steady rate as last read, which is read again only after an update that made particles. */
        private float rate;
        private boolean rateStale = true;

        /** Whether this loop's first spawning update is still to come, which reads its counts. */
        private boolean freshLoop;

        /** The particles this emitter made that are still alive, which a steady rate is capped by. */
        private final List<AddonParticle> alive = new ArrayList<>();
        private int cap;

        /** How far the emitter has moved since it started, which its travel events count in. */
        private float travelled;
        private Anchor was;

        /** How far the emitter moved in its last tick, in blocks a tick. */
        private Vec3 velocity = Vec3.ZERO;

        /** Set once whatever started the effect ends it, which it does on its next tick. */
        private boolean ended;

        private Running(ParticleDefinition definition, SimpleParticleType type, Entity following,
            Supplier<Anchor> anchor, int depth, MolangEnvironment.Queries queries,
            List<MolangExpression> preEffectScript) {
            this.definition = definition;
            this.type = type;
            this.following = following;
            this.anchor = anchor;
            this.depth = depth;
            this.queries = queries;

            ParticleDefinition.Emitter.LocalSpace local = definition.emitter().localSpace();
            this.space = local == null || !local.position() || following == null ? null
                : new Space(anchor, following, local.rotation());

            environment.setQueries((name, arguments) -> switch (name) {
                case "effect_emitter_count" -> MolangValue.of(emitters(definition));
                case "effect_particle_count" -> MolangValue.of(particles(definition));
                default -> queries == null ? MolangValue.ZERO : queries.query(name, arguments);
            });
            beginLoop();
            preEffectScript.forEach(statement -> statement.evaluate(environment));
            ParticleDefinition.Emitter.Initialization start = definition.emitter().initialization();
            if (start != null) start.creation().evaluate(environment);
        }

        /**
         * Starts a loop: its times are evaluated with the variables as they stand, then the emitter
         * randoms are rolled again and the age resets. The first loop starts before
         * `creation_expression` runs, so its times read nothing that expression sets.
         */
        private void beginLoop() {
            switch (definition.emitter().lifetime()) {
                case EmitterLifetime.Once once -> awake = once.activeTime().asFloat(environment);
                case EmitterLifetime.Looping looping -> {
                    awake = looping.activeTime().asFloat(environment);
                    asleep = Math.max(0f, looping.sleepTime().asFloat(environment));
                }
                case null, default -> awake = UNSTATED_ACTIVE_TIME;
            }
            randomise(environment, "emitter_random_");
            age = 0f;
            freshLoop = true;
            rateStale = true;
        }

        /** Starts the next loop once a looping emitter's age reaches its active and sleep time. */
        private void loopIfDue() {
            if (definition.emitter().lifetime() instanceof EmitterLifetime.Looping && age >= awake + asleep) {
                beginLoop();
            }
        }

        private Vec3 where() {
            return anchor.get().position();
        }
    }

    /** Starts an effect standing at a point. */
    public static void start(String identifier, Vec3 at) {
        Anchor anchor = Anchor.at(at);
        start(identifier, null, () -> anchor, 0, null, List.of());
    }

    /**
     * Starts an effect an entity's animation asked for: its emitter stands wherever `anchor` says at
     * each moment, answers the entity's queries, and runs the animation's `pre_effect_script` as it
     * starts. An effect not bound to the entity is given no entity to follow. What comes back ends
     * the emitter; the particles it made live out their lives.
     */
    public static Runnable start(String identifier, Entity following, Supplier<Anchor> anchor,
        MolangEnvironment.Queries queries, List<MolangExpression> preEffectScript) {
        return start(identifier, following, anchor, 0, queries, preEffectScript);
    }

    private static Runnable start(String identifier, Entity following, Supplier<Anchor> anchor, int depth,
        MolangEnvironment.Queries queries, List<MolangExpression> preEffectScript) {
        Running effect = made(identifier, following, anchor, depth, queries, preEffectScript);
        if (effect == null) return NOTHING;

        RUNNING.add(effect);
        return () -> effect.ended = true;
    }

    /** A new emitter of an effect, or null for an effect no pack defines or a chain gone too deep. */
    private static Running made(String identifier, Entity following, Supplier<Anchor> anchor, int depth,
        MolangEnvironment.Queries queries, List<MolangExpression> preEffectScript) {
        SimpleParticleType type = AddonParticles.typeOf(identifier);
        ParticleDefinition definition = AddonParticles.definitionOf(identifier);
        if (type == null || definition == null || depth > MAXIMUM_DEPTH) return null;

        return new Running(definition, type, following, anchor, depth, queries, preEffectScript);
    }

    /**
     * Advances every running effect by one update, dropping the ones that are over.
     *
     * An update is a client tick on which Java's particles move: none while the game is paused or
     * the level's ticks are frozen. A new effect first moves on the update after it was made, and
     * an effect's events may start other effects as it advances, so the effects of this update are
     * walked from a copy and anything started meanwhile first moves on the next one.
     */
    public static void tick() {
        PARTICLES.removeIf(particle -> !particle.isAlive());
        Minecraft client = Minecraft.getInstance();
        if (RUNNING.isEmpty() || client.level == null || client.isPaused()
            || !Platform.ticksRunNormally(client.level)) {
            return;
        }

        for (Running effect : List.copyOf(RUNNING)) {
            if (!advance(effect)) RUNNING.remove(effect);
        }
    }

    public static void clear() {
        RUNNING.clear();
        PARTICLES.clear();
    }

    /** How many emitters of one effect are running, which is what an effect's own Molang counts. */
    private static int emitters(ParticleDefinition definition) {
        return (int) RUNNING.stream()
            .filter(effect -> effect.definition.identifier().equals(definition.identifier())).count();
    }

    /** How many particles of one effect are alive, whether or not the emitter that made them still runs. */
    private static int particles(ParticleDefinition definition) {
        return (int) PARTICLES.stream().filter(particle -> particle.isAlive() && particle.madeBy(definition)).count();
    }

    /**
     * How many effects are in flight.
     *
     * Java has no emitter of its own: everything it draws is a particle placed one at a time, so
     * what is running here is every emitter in the world.
     */
    public static int running() {
        return RUNNING.size();
    }

    /**
     * The four random numbers Bedrock hands an emitter when it is created.
     *
     * An emitter rolls its own again as each loop starts.
     */
    private static void randomise(MolangEnvironment environment, String prefix) {
        for (int i = 1; i <= 4; i++) {
            environment.setVariable(prefix + i,
                MolangValue.of(ThreadLocalRandom.current().nextFloat()));
        }
    }

    /**
     * The variables a particle made at this moment reads and writes: its emitter's own, shared with
     * the emitter and every particle it makes, so each sees what the others set as it stands when an
     * expression runs. A particle made by no emitter of this mod has variables of its own.
     */
    public static MolangEnvironment scope() {
        return emitting == null ? new MolangEnvironment() : emitting.environment;
    }

    /** The emitter making a particle at this moment, or null where no emitter of this mod makes it. */
    public static Emitter making() {
        return emitting;
    }

    /**
     * Counts a particle among its effect's, and among the emitter making particles at this moment, and
     * puts it in the entity's space where the emitter's `emitter_local_space` asks for that.
     */
    public static void adopt(AddonParticle particle) {
        PARTICLES.add(particle);
        if (emitting == null) return;
        emitting.alive.add(particle);
        if (emitting.space != null) particle.carriedBy(emitting.space);
    }

    /**
     * The velocity a particle made at this moment takes on from its emitter, in blocks a tick:
     * the emitter's own where its `emitter_local_space` asks for it and it is bound to an entity.
     */
    public static Vec3 inheritedVelocity() {
        if (emitting == null || emitting.following == null) return Vec3.ZERO;

        ParticleDefinition.Emitter.LocalSpace local = emitting.definition.emitter().localSpace();
        return local != null && local.velocity() ? emitting.velocity : Vec3.ZERO;
    }

    /** Writes each curve's answer to the Molang variable it is named after. */
    public static void evaluateCurves(ParticleDefinition definition, MolangEnvironment environment) {
        for (Map.Entry<String, ParticleCurve> curve : definition.curves().entrySet()) {
            environment.setVariable(curve.getKey(), MolangValue.of(curve.getValue().at(environment)));
        }
    }

    /**
     * Whether the effect is still going after this tick.
     *
     * A tick runs in Bedrock's order: the emitter ages and its built-ins are written, its lifetime
     * decides whether it is active, its `per_update_expression` runs, a loop that is due starts, its
     * lifetime decides whether it is over, and only then are its particles made. On the first update
     * the creation event comes after the particles.
     */
    private static boolean advance(Running effect) {
        boolean first = effect.lived == 0f;
        float was = effect.age;
        effect.lived += UPDATE_SECONDS;
        effect.age += UPDATE_SECONDS;
        if (effect.ended || effect.lived > MAXIMUM_SECONDS
            || effect.following != null && effect.following.isRemoved()) {
            expire(effect);
            return false;
        }

        effect.environment.setVariable("emitter_age", MolangValue.of(effect.age));
        effect.environment.setVariable("emitter_lifetime", MolangValue.of(effect.awake));
        effect.environment.setVariable("entity_scale", MolangValue.of(scale(effect.following)));
        evaluateCurves(effect.definition, effect.environment);

        boolean active = active(effect, first);

        ParticleDefinition.Emitter.Initialization start = effect.definition.emitter().initialization();
        if (start != null) start.perUpdate().evaluate(effect.environment);
        timeline(effect, was);
        effect.loopIfDue();
        travelled(effect);

        boolean over = over(effect);
        if (over) expire(effect);
        if (active && (!over || first)) emit(effect);
        if (first) raise(effect, effect.definition.emitter().events().creation());
        return !over;
    }

    private static void expire(Running effect) {
        raise(effect, effect.definition.emitter().events().expiration());
    }

    /** How much bigger than usual the entity the effect hangs off is drawn. */
    private static float scale(Entity following) {
        return following instanceof LivingEntity living ? living.getScale() : 1f;
    }

    /** Raises the timeline events the emitter passed over during this tick, on every loop. */
    private static void timeline(Running effect, float was) {
        for (ParticleEvent.Moment moment : effect.definition.emitter().events().timeline()) {
            if (moment.at() > was && moment.at() <= effect.age) raise(effect, moment.events());
        }
    }

    /**
     * Raises the travel events the emitter has now moved far enough for.
     *
     * A looping distance comes round again every time the emitter covers it, so the count of whole
     * distances behind it is what says whether this tick crossed another one.
     */
    private static void travelled(Running effect) {
        Anchor here = effect.anchor.get();
        float before = effect.travelled;
        if (effect.was != null) {
            effect.velocity = here.velocitySince(effect.was);
            effect.travelled += (float) effect.velocity.length();
        }
        effect.was = here;

        for (ParticleEvent.Travel travel : effect.definition.emitter().events().travel()) {
            boolean reached = travel.looping()
                ? (int) (effect.travelled / travel.distance()) > (int) (before / travel.distance())
                : before < travel.distance() && effect.travelled >= travel.distance();
            if (reached) raise(effect, travel.events());
        }
    }

    /**
     * Whether the emitter is making particles at this moment: an expression emitter is told, and any
     * other is up to and including its active time, and on its first tick whatever that time is.
     */
    private static boolean active(Running effect, boolean first) {
        return effect.definition.emitter().lifetime() instanceof EmitterLifetime.Expression expression
            ? expression.activation().evaluate(effect.environment).truthy()
            : first || effect.age <= effect.awake;
    }

    /** Whether the effect has finished for good, rather than merely pausing. */
    private static boolean over(Running effect) {
        return switch (effect.definition.emitter().lifetime()) {
            case EmitterLifetime.Expression expression ->
                expression.expiration().evaluate(effect.environment).truthy();
            case EmitterLifetime.Looping ignored -> false;
            case null, default -> effect.age > effect.awake;
        };
    }

    /**
     * Makes this update's particles.
     *
     * An instant rate makes its whole count on each loop's first spawning update. A steady rate
     * gathers the seconds of every spawning update, across loops, makes a particle for each whole
     * `1 / spawn_rate` of them and keeps the rest. Its `max_particles` is read on each loop's first
     * spawning update, and its `spawn_rate` then and after every update that made particles.
     */
    private static void emit(Running effect) {
        boolean fresh = effect.freshLoop;
        effect.freshLoop = false;
        int wanted = switch (effect.definition.emitter().rate()) {
            case null -> fresh ? 1 : 0;
            case EmitterRate.Instant instant -> fresh
                ? Math.clamp((int) instant.numParticles().asFloat(effect.environment), 0, MAXIMUM_PARTICLES) : 0;
            case EmitterRate.Manual ignored -> 0;
            case EmitterRate.Steady steady -> steadyCount(effect, steady, fresh);
        };
        if (wanted <= 0) return;

        makeParticles(effect, effect.where(), Vec3.ZERO, Math.min(wanted, MAXIMUM_PARTICLES));
    }

    /**
     * Makes particles of an emitter at a point, each moving at `velocity` in blocks a tick on top of
     * what the effect gives it. A particle's own events may make particles of another emitter while
     * this one is making them, so the emitter making particles before is put back afterwards.
     */
    private static void makeParticles(Running effect, Vec3 where, Vec3 velocity, int count) {
        Running before = emitting;
        emitting = effect;
        try {
            for (int i = 0; i < count; i++) {
                Minecraft.getInstance().level.addParticle(effect.type, where.x, where.y, where.z,
                    velocity.x, velocity.y, velocity.z);
            }
        } finally {
            emitting = before;
        }
    }

    private static int steadyCount(Running effect, EmitterRate.Steady steady, boolean fresh) {
        if (fresh) {
            effect.cap = Math.min((int) steady.maxParticles().asFloat(effect.environment), MAXIMUM_PARTICLES);
        }
        if (effect.rateStale) {
            effect.rate = steady.spawnRate().asFloat(effect.environment);
            effect.rateStale = false;
        }
        effect.accumulated += UPDATE_SECONDS;
        if (!(effect.rate > 0f)) return 0;

        int count = (int) (effect.accumulated * effect.rate);
        effect.accumulated %= 1f / effect.rate;

        effect.alive.removeIf(particle -> !particle.isAlive());
        int made = effect.cap > 0 ? Math.min(count, Math.max(0, effect.cap - effect.alive.size())) : count;
        effect.rateStale = made > 0;
        return made;
    }

    /** Raises an emitter's events where it stands this tick, moving at its velocity of this tick. */
    private static void raise(Running effect, List<String> names) {
        fire(effect.definition, names, effect.environment, effect.where(), effect.velocity, effect, effect.depth);
    }

    /**
     * Raises the named events of a particle, read from the Bedrock client 1.26.65.1: at the emitter's
     * place and velocity where the emitter is bound to an entity and its `emitter_local_space` names a
     * position or a rotation, and at the particle's own otherwise. `velocity` is in blocks a tick, and
     * `emitter` is the one that made the particle, or null.
     */
    public static void fire(ParticleDefinition definition, List<String> names, MolangEnvironment environment,
        Emitter emitter, Vec3 at, Vec3 velocity) {
        Running source = (Running) emitter;
        ParticleDefinition.Emitter.LocalSpace local = source == null ? null
            : source.definition.emitter().localSpace();
        boolean fromEmitter = source != null && source.following != null && local != null
            && (local.position() || local.rotation());
        fire(definition, names, environment, fromEmitter ? source.where() : at,
            fromEmitter ? source.velocity : velocity, source, source == null ? 0 : source.depth);
    }

    /** `source` is the emitter the events are raised through, or null where there is none. */
    private static void fire(ParticleDefinition definition, List<String> names, MolangEnvironment environment,
        Vec3 at, Vec3 velocity, Running source, int depth) {
        for (String name : names) {
            ParticleEvent event = definition.event(name);
            if (event != null) run(definition, event, new Raised(environment, at, velocity, source, depth));
        }
    }

    /**
     * Where and how an event was raised: the raising emitter's variables, the event's place and
     * velocity in blocks a tick, the emitter it was raised through, and how deep in a chain of
     * effects starting effects it is.
     */
    private record Raised(MolangEnvironment environment, Vec3 at, Vec3 velocity, Running source, int depth) {
    }

    /**
     * One event node, which may do several things at once, in Bedrock's order: the effect it names,
     * then its sound at the event's place, its expression on the raising emitter's variables and its
     * log line.
     *
     * `sequence` runs each of its nodes and `randomize` picks one of them by weight, so a node is a
     * small tree and this walks it.
     */
    private static void run(ParticleDefinition definition, ParticleEvent event, Raised raised) {
        if (raised.depth() > MAXIMUM_DEPTH) return;
        if (event.particle() != null) show(event.particle(), raised);
        if (event.sound() != null) play(definition, event.sound(), raised.at());
        if (event.expression() != null) event.expression().evaluate(raised.environment());
        if (event.log() != null) McAddon.LOGGER.debug("Particle event: {}", event.log());

        event.sequence().forEach(node -> run(definition, node, raised));
        chosen(event, raised.environment()).ifPresent(node -> run(definition, node, raised));
    }

    /** The one node a weighted choice landed on, or nothing when there were none to choose from. */
    private static Optional<ParticleEvent> chosen(ParticleEvent event,
        MolangEnvironment environment) {
        float total = 0;
        for (ParticleEvent.Chance chance : event.randomize()) total += Math.max(0f, chance.weight());
        if (total <= 0) return Optional.empty();

        float wanted = environment.variable("particle_random_1").asFloat() * total;
        for (ParticleEvent.Chance chance : event.randomize()) {
            wanted -= Math.max(0f, chance.weight());
            if (wanted <= 0) return Optional.of(chance.event());
        }
        return Optional.of(event.randomize().get(event.randomize().size() - 1).event());
    }

    /**
     * Shows the effect an event names, read from the Bedrock client 1.26.65.1. Its
     * `pre_effect_expression` runs on the emitter of the new effect, never on the raising one.
     *
     * `particle` and `particle_with_velocity` make one particle at the event's place through the
     * raising emitter's own emitter of that effect, the second moving at the event's velocity.
     * `emitter_bound` raised through an emitter bound to an entity binds the new emitter to the same
     * entity and locator, whether the emitter or one of its particles raised it, so it follows them
     * after the raising emitter is gone. Any other `emitter` is left standing at the event's place.
     */
    private static void show(ParticleEvent.Visual visual, Raised raised) {
        List<MolangExpression> before = visual.before() == null ? List.of() : List.of(visual.before());
        Running source = raised.source();
        if ("particle".equals(visual.type())) {
            single(visual, raised, Vec3.ZERO);
        } else if ("particle_with_velocity".equals(visual.type())) {
            single(visual, raised, raised.velocity());
        } else if ("emitter_bound".equals(visual.type()) && source != null && source.following != null) {
            start(visual.effect(), source.following, source.anchor, raised.depth() + 1, source.queries, before);
        } else {
            Anchor anchor = Anchor.at(raised.at());
            start(visual.effect(), null, () -> anchor, raised.depth() + 1, null, before);
        }
    }

    /**
     * Makes one particle of the effect an event names, from the raising emitter's own emitter of that
     * effect, which stands at no place and is made the first time an event names it. The event's
     * `pre_effect_expression` runs on that emitter each time first. With no raising emitter the
     * particle comes from an emitter of its own.
     */
    private static void single(ParticleEvent.Visual visual, Raised raised, Vec3 velocity) {
        Supplier<Running> fresh = () -> made(visual.effect(), null, () -> Anchor.at(Vec3.ZERO),
            raised.depth() + 1, null, List.of());
        Running child = raised.source() == null ? fresh.get()
            : raised.source().children.computeIfAbsent(visual.effect(), name -> fresh.get());
        if (child == null || Minecraft.getInstance().level == null) return;

        if (visual.before() != null) visual.before().evaluate(child.environment);
        makeParticles(child, raised.at(), velocity, 1);
    }

    /** Plays one of the pack's own sound events, under the namespace the effect itself carries. */
    private static void play(ParticleDefinition definition, String soundId, Vec3 at) {
        if (Minecraft.getInstance().level == null) return;

        String namespace = Names.split(definition.identifier(), "mcaddon").namespace();
        Names.Identifier name = Names.soundEvent(soundId, namespace);
        SoundEvent sound = BuiltInRegistries.SOUND_EVENT
            .getOptional(Platform.id(name.namespace(), name.path())).orElse(null);
        if (sound == null) return;

        Minecraft.getInstance().level.playLocalSound(at.x, at.y, at.z, sound, SoundSource.AMBIENT,
            1f, 1f, false);
    }
}
