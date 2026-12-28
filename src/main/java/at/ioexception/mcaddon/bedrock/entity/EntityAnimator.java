package at.ioexception.mcaddon.bedrock.entity;

import at.ioexception.mcaddon.bedrock.BedrockAssets;
import at.ioexception.mcaddon.bedrock.animation.AnimationAction;
import at.ioexception.mcaddon.bedrock.animation.AnimationController;
import at.ioexception.mcaddon.bedrock.animation.AnimationPlayer;
import at.ioexception.mcaddon.bedrock.animation.BonePose;
import at.ioexception.mcaddon.bedrock.animation.PlayedAnimation;
import at.ioexception.mcaddon.bedrock.molang.MolangEnvironment;
import at.ioexception.mcaddon.bedrock.molang.MolangExpression;
import at.ioexception.mcaddon.bedrock.molang.MolangParser;
import at.ioexception.mcaddon.bedrock.molang.MolangValue;
import at.ioexception.mcaddon.bedrock.model.BedrockBone;
import at.ioexception.mcaddon.bedrock.model.BedrockGeometry;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs one entity's whole animation script.
 *
 * Each frame the entity's `pre_animation` statements set up its variables, then its controllers and
 * its `animate` list run in order. An entry is either a clip, which contributes to the pose
 * directly, or a controller, which is a state machine that decides which clips to run.
 */
public final class EntityAnimator {
    private final BedrockAssets assets;
    private final Entity entity;
    private final ClientEntityDefinition definition;
    private final AnimationPlayer player;
    private final Map<String, ControllerState> controllers = new HashMap<>();

    /** The model a query reads, flattened once, because a query is asked again on every frame. */
    private final Map<String, BedrockBone> bonesByName = new HashMap<>();
    private final Map<String, Vector3f> locators = new HashMap<>();

    /**
     * Clips started outside the animate list, which the list must not switch off again, by the
     * controller each runs in.
     */
    private final Map<String, Direct> direct = new HashMap<>();

    private record Direct(String clip, PlayedAnimation request) {
    }

    /** Each controller state's own clips, worked out once, since the pack's files do not change. */
    private final Map<AnimationController.State, Set<String>> ownClips = new IdentityHashMap<>();

    private boolean initialised;

    /** The furthest moment the clips were moved to, in seconds of the entity's life, which the pose stands at. */
    private float posedAt;
    /** How many times the clips were moved, which changes whenever the pose may have. */
    private int poses;
    private MolangEnvironment published;
    private AnimationPlayer.EffectSink listener = AnimationPlayer.EffectSink.NONE;

    /**
     * Names every effect through this entity's own definition before passing it on.
     *
     * A pack writes short names that only the entity's definition turns into a sound event or a
     * particle identifier, so whoever listens is handed real ids.
     */
    public void setEffects(AnimationPlayer.EffectSink effects) {
        listener = effects;
        player.setEffects(new AnimationPlayer.EffectSink() {
            @Override
            public void sound(String effect) {
                listener.sound(definition.resolveSound(effect));
            }

            @Override
            public Runnable particle(String effect, String locator, List<MolangExpression> preEffectScript,
                boolean bound) {
                return listener.particle(definition.resolveParticle(effect), locator, preEffectScript, bound);
            }
        });
    }

    /** Where one controller currently sits, how long it has been there, and what it is leaving. */
    private static final class ControllerState {
        String state;
        float timeInState;

        /** The state being crossed out of, kept running until its own blend transition is over. */
        AnimationController.State leaving;
        float crossFadeSeconds;
        float crossFadeLength;

        /** What ends each effect the current state started, which Bedrock does as the state is left. */
        final List<Runnable> effects = new ArrayList<>();

        /** How strongly the state being left still applies, which falls to zero over its length. */
        float weightOfLeaving() {
            return crossFadeLength <= 0f ? 0f : crossFadeSeconds / crossFadeLength;
        }

        void endEffects() {
            effects.forEach(Runnable::run);
            effects.clear();
        }
    }

    public EntityAnimator(BedrockAssets assets, Entity entity, ClientEntityDefinition definition) {
        this.assets = assets;
        this.entity = entity;
        this.definition = definition;
        this.player = new AnimationPlayer(assets, entity);

        String named = definition.queryableGeometry();
        BedrockGeometry geometry = named == null ? null : assets.geometry(named);
        if (geometry == null) return;

        for (BedrockBone bone : geometry.bones()) {
            bonesByName.putIfAbsent(bone.name(), bone);
            bone.locators().forEach((name, locator) -> locators.putIfAbsent(name, locator.offset()));
        }
    }

    public MolangEnvironment environment() {
        return player.environment();
    }

    /**
     * This entity's scope as whatever it is carrying may read it.
     *
     * Built once, because a link is followed on every frame and the view behind it holds no state
     * of its own.
     */
    public MolangEnvironment published() {
        if (published == null) published = environment().publishedAs(definition.publishedVariables());
        return published;
    }

    public AnimationPlayer player() {
        return player;
    }

    public ClientEntityDefinition definition() {
        return definition;
    }

    public float posedAt() {
        return posedAt;
    }

    public int poses() {
        return poses;
    }

    public void tick(float deltaSeconds, float lifeTimeSeconds) {
        posedAt = Math.max(posedAt, lifeTimeSeconds);
        poses++;
        MolangEnvironment environment = player.environment();
        environment.setLifeTime(lifeTimeSeconds);
        environment.setDeltaTime(deltaSeconds);

        if (!initialised) {
            for (MolangExpression statement : definition.initialize()) statement.evaluate(environment);
            initialised = true;
        }
        for (MolangExpression statement : definition.preAnimation()) statement.evaluate(environment);

        Set<String> wanted = new HashSet<>();
        // A controller named in the definition itself runs on every frame, ahead of the animate list.
        for (String controller : definition.animationControllers().values()) {
            collect(controller, deltaSeconds, 1f, false, wanted);
        }
        for (ClientEntityDefinition.Gated entry : definition.animate()) {
            float blend = blendOf(entry.condition());
            if (blend > 0f) collect(entry.name(), deltaSeconds, blend, false, wanted);
        }

        // A clip nobody asked for this frame has been switched off, so it stops rather than lingers.
        Set<String> started = new HashSet<>();
        direct.values().forEach(running -> started.add(running.clip()));
        for (String playing : player.playing()) {
            if (!wanted.contains(playing) && !started.contains(playing)) player.stop(playing);
        }

        List<PlayedAnimation> ended = direct.values().stream()
            .filter(running -> !player.isPlaying(running.clip()))
            .map(Direct::request)
            .toList();
        ended.forEach(request -> direct.remove(request.controller()));
        ended.stream()
            .filter(request -> assets.animation(definition.resolveAnimation(request.nextState())) != null)
            .map(PlayedAnimation::following)
            .forEach(this::playDirect);
        player.tick(deltaSeconds);
    }

    private void collect(String shortName, float deltaSeconds, float weight, boolean shortestPath,
        Set<String> wanted) {
        String resolved = definition.resolveAnimation(shortName);

        if (direct.containsKey(shortName) || direct.containsKey(resolved)) return;

        AnimationController controller = assets.animationController(resolved);
        if (controller == null) {
            player.ensurePlaying(resolved, weight, shortestPath);
            wanted.add(resolved);
            return;
        }
        runController(controller, deltaSeconds, weight, wanted);
    }

    /**
     * Advances one controller: takes the first transition whose condition holds, then asks for the
     * clips its current state names.
     *
     * A state declaring a `blend_transition` is crossed out of rather than left, so its clips keep
     * running at a falling weight while the state it moved to comes up at a rising one.
     *
     * A controller moves at most once a frame, and entering its first state is that frame's move: the
     * first state's `on_entry` runs and its clips play before any of its transitions is asked, so a
     * first state that leaves on `1` still sets what its `on_entry` sets and starts its clips once.
     */
    private void runController(AnimationController controller, float deltaSeconds, float weight,
        Set<String> wanted) {
        MolangEnvironment environment = player.environment();
        boolean firstRun = !controllers.containsKey(controller.name());
        ControllerState current = controllers.computeIfAbsent(controller.name(), name -> {
            ControllerState fresh = new ControllerState();
            fresh.state = controller.initialState();
            return fresh;
        });

        AnimationController.State state = controller.states().get(current.state);
        if (state == null) return;

        if (firstRun) {
            for (AnimationAction statement : state.onEntry()) statement.run(entity, environment);
            fireStateEffects(state, current);
        }

        current.timeInState += deltaSeconds;
        current.crossFadeSeconds = Math.max(0f, current.crossFadeSeconds - deltaSeconds);
        environment.setStateTime(current.timeInState);

        // Whether the clips have finished is asked of the state's own clips rather than of every
        // clip the entity runs, so a looping idle beside them cannot hold a state forever.
        player.scopeFinishedTo(ownClips.computeIfAbsent(state, this::ownClipsOf));
        for (AnimationController.Transition transition : firstRun ? List.<AnimationController.Transition>of()
            : state.transitions()) {
            if (!transition.condition().evaluate(environment).truthy()) continue;
            if (!controller.states().containsKey(transition.target())) continue;

            for (AnimationAction statement : state.onExit()) statement.run(entity, environment);
            current.endEffects();
            current.leaving = state;
            current.crossFadeSeconds = state.blendTransition();
            current.crossFadeLength = state.blendTransition();
            current.state = transition.target();
            current.timeInState = 0f;
            state = controller.states().get(current.state);
            for (AnimationAction statement : state.onEntry()) statement.run(entity, environment);
            fireStateEffects(state, current);
            break;
        }
        player.scopeFinishedTo(null);
        for (AnimationController.Variable variable : state.variables()) variable.apply(environment);

        // A crossing is shaped by the state being left, whose blend_transition decides how long it
        // takes, so both sides of it take the short way round when that state asks for it.
        float leaving = current.weightOfLeaving();
        if (leaving <= 0f) current.leaving = null;
        boolean shortestPath = current.leaving == null
            ? state.blendViaShortestPath() : current.leaving.blendViaShortestPath();
        if (current.leaving != null) {
            playState(current.leaving, deltaSeconds, weight * leaving, shortestPath, wanted);
        }
        playState(state, deltaSeconds, weight * (1f - leaving), shortestPath, wanted);
    }

    private Set<String> ownClipsOf(AnimationController.State state) {
        return Set.copyOf(state.animations().stream()
            .map(entry -> definition.resolveAnimation(entry.animation()))
            .filter(name -> assets.animationController(name) == null).toList());
    }

    /** The clips one controller state asks for, each at its own blend value times the state's weight. */
    private void playState(AnimationController.State state, float deltaSeconds, float weight,
        boolean shortestPath, Set<String> wanted) {
        for (AnimationController.Entry entry : state.animations()) {
            float blend = blendOf(entry.weight());
            if (blend > 0f) collect(entry.animation(), deltaSeconds, weight * blend, shortestPath, wanted);
        }
    }

    /**
     * How strongly an entry of an animate list or of a controller state applies.
     *
     * The expression beside a name is a blend value rather than a condition: Mojang's own walk
     * clips are written `{"walk": "query.modified_move_speed"}` so a slow mob only half walks. A
     * value at or below zero leaves the clip off, and a string counts as the condition it reads as.
     */
    private float blendOf(MolangExpression expression) {
        if (expression == null) return 1f;

        MolangValue value = expression.evaluate(player.environment());
        if (value.isText()) return value.truthy() ? 1f : 0f;
        return Math.max(0f, value.asFloat());
    }

    /**
     * A controller state's own effects, which fire once as the state is entered. Its particle effects
     * run until the state is left, which ends them however long they would have run.
     */
    private void fireStateEffects(AnimationController.State state, ControllerState current) {
        for (String effect : state.soundEffects()) listener.sound(definition.resolveSound(effect));
        for (AnimationController.Effect effect : state.particleEffects()) {
            current.effects.add(listener.particle(definition.resolveParticle(effect.effect()),
                effect.locator(), effect.preEffectScript(), effect.bound()));
        }
    }

    /** Plays a clip outside the animate list, which is how a spoken line is delivered. */
    public void playDirect(PlayedAnimation request) {
        String stopExpression = request.stopExpression();
        MolangExpression stop = stopExpression.isBlank() ? null : MolangParser.parse(stopExpression);
        String resolved = definition.resolveAnimation(request.animation());
        Direct replaced = direct.put(request.controller(), new Direct(resolved, request));
        if (replaced != null && !replaced.clip().equals(resolved)) player.stop(replaced.clip());
        player.play(resolved, stop, request.blendOutSeconds());
    }

    public BonePose poseOf(String bone) {
        return player.poseOf(bone);
    }

    /** One bone of the model as the pack modelled it, or null when the model has no such bone. */
    public BedrockBone bone(String name) {
        return bonesByName.get(name);
    }

    /** Where a named locator sits in the model, whichever bone carries it. */
    public Vector3f locator(String name) {
        return locators.get(name);
    }

    /**
     * How far the whole model is grown on each axis.
     *
     * A pack may say it once for all three or once per axis, and the two multiply, so a slime that
     * grows with age and squashes as it lands does both at the same time.
     */
    public Vector3f scale() {
        MolangEnvironment environment = player.environment();
        float uniform = number(definition.scale(), environment);
        return new Vector3f(
            uniform * number(definition.scaleX(), environment),
            uniform * number(definition.scaleY(), environment),
            uniform * number(definition.scaleZ(), environment));
    }

    private static float number(MolangExpression expression, MolangEnvironment environment) {
        return expression == null ? 1f : expression.asFloat(environment);
    }
}
