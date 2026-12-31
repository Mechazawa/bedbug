package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.animation.AnimationPlayer;
import at.ioexception.mcaddon.bedrock.animation.BonePose;
import at.ioexception.mcaddon.bedrock.molang.MolangParser;
import at.ioexception.mcaddon.entity.AddonEntity;

import java.util.List;

/**
 * An entity's whole animation script run on a clock of the test's own, a tick at a time.
 *
 * It is built the way the renderer builds the animator it draws an entity with, from the same pack
 * and against the same entity, and is then moved on by whole ticks rather than by however long a
 * frame took, so a bone's pose can be asked for at an exact moment. The clips' sounds and particles
 * go nowhere, so a clock run beside the real one leaves nothing in the world.
 */
public final class ScriptClock {
    private final AddonClientAssets.Binding binding;
    private final Animators.Entry entry;
    private final AddonEntity entity;
    private int ticks;

    private ScriptClock(AddonClientAssets.Binding binding, Animators.Entry entry, AddonEntity entity) {
        this.binding = binding;
        this.entry = entry;
        this.entity = entity;
    }

    public static ScriptClock of(AddonEntity entity) {
        AddonClientAssets.Binding binding = AddonClientAssets.of(AddonEntityRenderer.identifierOf(entity));
        Animators.Entry entry = Animators.Entry.of(entity, binding, false, 0);
        entry.animator().setEffects(AnimationPlayer.EffectSink.NONE);
        return new ScriptClock(binding, entry, entity);
    }

    public void tick() {
        ticks++;
        entry.advance(0f, ticks, "");
    }

    /** What the clips have done to a bone, or a pose at rest where nothing has touched it. */
    public BonePose pose(String bone) {
        BonePose pose = entry.animator().poseOf(bone);
        return pose == null ? new BonePose() : pose;
    }

    /**
     * A variable of the entity's script as it stands now, zero where nothing has set it. A name may
     * go on into the struct the variable holds, as `pose.r.y` does.
     */
    public float variable(String name) {
        return MolangParser.parse("v." + name).asFloat(entry.animator().environment());
    }

    /** What the entity's animations hand their sounds and particles to in a frame of the game. */
    public AnimationPlayer.EffectSink effects() {
        return AddonEffects.of(entity, entry.animator(), binding.models());
    }

    /** The passes the entity's render controllers pick from the script as it stands now. */
    public List<AddonModels.Pass> passes() {
        return binding.models().resolve(entry.animator());
    }
}
