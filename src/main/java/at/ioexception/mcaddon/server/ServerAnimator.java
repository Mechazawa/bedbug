package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.bedrock.BedrockAssets;
import at.ioexception.mcaddon.bedrock.animation.AnimationAction;
import at.ioexception.mcaddon.bedrock.animation.AnimationController;
import at.ioexception.mcaddon.bedrock.animation.AnimationPlayer;
import at.ioexception.mcaddon.bedrock.behaviour.AnimationScript;
import at.ioexception.mcaddon.bedrock.entity.EntityQueries;
import at.ioexception.mcaddon.bedrock.molang.MolangEnvironment;
import at.ioexception.mcaddon.state.AddonState;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs one entity's behaviour pack animation script.
 *
 * A behaviour pack's clip animates what the entity is rather than where its bones are: each moment
 * on the timeline raises one of the entity's own events, runs a command as the entity, or assigns a
 * Molang variable the controllers read back. The state machine picking those moments is the same one
 * a resource pack uses to pick a walk cycle, which is why both sides are read and run by the same
 * code.
 *
 * Only the entries the entity's `scripts.animate` lists run, and an entry written with a condition
 * runs only while that condition holds.
 */
public final class ServerAnimator {
    private static final float SECONDS_PER_TICK = 1f / 20f;

    private final Entity entity;
    private final BedrockAssets clips;
    private final AnimationScript script;
    private final AnimationPlayer player;

    /** Which state each controller sits in, and how long it has been there. */
    private final Map<String, StateOf> controllers = new HashMap<>();

    private static final class StateOf {
        String name;
        float seconds;
    }

    public ServerAnimator(Entity entity, BedrockAssets clips, AnimationScript script) {
        this.entity = entity;
        this.clips = clips;
        this.script = script;
        this.player = new AnimationPlayer(clips, entity);
        AddonState state = ServerSession.stateOf(entity);
        player.environment().setQueries(new EntityQueries(entity, player, EntityQueries.Drawn.NONE,
            () -> state == null ? Map.of() : state.properties(entity.getUUID()), false));
        if (state != null) player.environment().shareTemporaries(state.temporaries());
    }

    public MolangEnvironment environment() {
        return player.environment();
    }

    public void tick() {
        MolangEnvironment environment = player.environment();
        environment.setLifeTime(entity.tickCount * SECONDS_PER_TICK);
        environment.setDeltaTime(SECONDS_PER_TICK);

        Set<String> wanted = new HashSet<>();
        for (AnimationScript.Gated entry : script.animate()) {
            if (entry.condition() != null && !entry.condition().evaluate(environment).truthy()) continue;
            collect(script.resolve(entry.name()), wanted);
        }

        // A clip the script stopped asking for this tick has been switched off rather than left.
        for (String playing : player.playing()) {
            if (!wanted.contains(playing)) player.stop(playing);
        }
        player.tick(SECONDS_PER_TICK);
    }

    private void collect(String resolved, Set<String> wanted) {
        AnimationController controller = clips.animationController(resolved);
        if (controller == null) {
            // Nothing here poses a bone: a behaviour pack's clips run a timeline rather than a model.
            player.ensurePlaying(resolved, 1f, false);
            wanted.add(resolved);
            return;
        }
        runController(controller, wanted);
    }

    /**
     * Advances one controller: takes the first transition whose condition holds, then asks for the
     * clips its state names.
     *
     * A state's `on_entry` runs as it is reached and its `on_exit` as it is left, which is where a
     * behaviour pack puts the command or the event the state stands for. Blending has nothing to
     * blend here, so a state is left rather than crossed out of.
     *
     * A controller moves at most once a tick, and entering its first state is that tick's move, so
     * the first state's clips play once even when a transition out of it already holds. A pack
     * writing a first state that leaves on `1` relies on that to run its clips' timelines once.
     */
    private void runController(AnimationController controller, Set<String> wanted) {
        MolangEnvironment environment = player.environment();
        boolean firstRun = !controllers.containsKey(controller.name());
        StateOf current = controllers.computeIfAbsent(controller.name(), name -> {
            StateOf fresh = new StateOf();
            fresh.name = controller.initialState();
            return fresh;
        });

        AnimationController.State state = controller.states().get(current.name);
        if (state == null) return;

        if (firstRun) run(state.onEntry(), environment);

        current.seconds += SECONDS_PER_TICK;
        environment.setStateTime(current.seconds);

        // The finished queries answer for the state's own clips, as on the client.
        player.scopeFinishedTo(state.animations().stream()
            .map(entry -> script.resolve(entry.animation()))
            .filter(name -> clips.animationController(name) == null).toList());
        for (AnimationController.Transition transition : firstRun ? List.<AnimationController.Transition>of()
            : state.transitions()) {
            if (!transition.condition().evaluate(environment).truthy()) continue;
            if (!controller.states().containsKey(transition.target())) continue;

            run(state.onExit(), environment);
            current.name = transition.target();
            current.seconds = 0f;
            state = controller.states().get(current.name);
            run(state.onEntry(), environment);
            break;
        }
        player.scopeFinishedTo(null);
        for (AnimationController.Variable variable : state.variables()) variable.apply(environment);

        for (AnimationController.Entry entry : state.animations()) {
            if (entry.weight() != null && !entry.weight().evaluate(environment).truthy()) continue;
            collect(script.resolve(entry.animation()), wanted);
        }
    }

    private void run(Iterable<AnimationAction> actions, MolangEnvironment environment) {
        for (AnimationAction action : actions) action.run(entity, environment);
    }
}
