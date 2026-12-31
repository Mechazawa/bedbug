package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.animation.AnimationPlayer;
import at.ioexception.mcaddon.bedrock.entity.ClientEntityDefinition;
import at.ioexception.mcaddon.bedrock.entity.EntityAnimator;
import at.ioexception.mcaddon.bedrock.molang.MolangExpression;
import at.ioexception.mcaddon.convert.BedrockParticles;
import at.ioexception.mcaddon.convert.Names;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.AddonParticles;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;
import java.util.function.Supplier;

/**
 * The sounds and particles an entity's animations ask for, played where the entity is.
 *
 * Both are client effects in Bedrock: they are fired by the animation as it runs rather than sent by
 * a server, which is why a player who cannot see the entity hears and sees nothing.
 */
public final class AddonEffects {
    private AddonEffects() {
    }

    /** Binds an animator to the entity it is drawn on, so its effects land in the world. */
    public static AnimationPlayer.EffectSink of(Entity entity, EntityAnimator animator, AddonModels models) {
        String namespace = models.converted().namespace();
        return new AnimationPlayer.EffectSink() {
            @Override
            public void sound(String soundId) {
                play(entity, namespace, soundId);
            }

            @Override
            public Runnable particle(String particleId, String locator, List<MolangExpression> preEffectScript,
                boolean bound) {
                return spawn(entity, animator, models, particleId, locator, preEffectScript, bound);
            }
        };
    }

    /**
     * Plays one of the pack's own sound events at the entity.
     *
     * A definition name keeps its own namespace when it has one, and otherwise belongs to the pack
     * that named it, which is the rule the conversion registered the events under.
     */
    private static void play(Entity entity, String namespace, String soundId) {
        if (soundId == null || entity.level() == null) return;

        Names.Identifier name = Names.soundEvent(soundId, namespace);
        SoundEvent event = BuiltInRegistries.SOUND_EVENT
            .getOptional(Platform.id(name.namespace(), name.path())).orElse(null);
        if (event == null) return;

        entity.level().playLocalSound(entity.getX(), entity.getY(), entity.getZ(), event,
            SoundSource.NEUTRAL, 1f, 1f, false);
    }

    /**
     * Shows a particle effect at the locator it is anchored to, or at the entity when it names none.
     *
     * A bound effect follows the locator as the entity moves and animates. One the pack unbinds is
     * left in the world where the locator was as it started, or, with no such locator, where the
     * entity stood at its last tick, which is the place Bedrock starts it at.
     *
     * A pack's own particle definitions have no Java counterpart, so what can be shown is the vanilla
     * effect a Bedrock id names. Anything else is counted and reported by `/mcaddon entities` rather
     * than silently doing nothing. A vanilla effect is one particle, so there is no emitter to end.
     */
    private static Runnable spawn(Entity entity, EntityAnimator animator, AddonModels models, String particleId,
        String locator, List<MolangExpression> preEffectScript, boolean bound) {
        if (particleId == null || entity.level() == null) return AddonEmitters.NOTHING;

        AddonEmitters.Anchor placed = anchor(entity, animator, models, locator);
        Vec3 at = bound || placed.turn() != null ? placed.position() : new Vec3(entity.xo, entity.yo, entity.zo);
        if (AddonParticles.definitionOf(particleId) != null) {
            AddonEmitters.Anchor left = AddonEmitters.Anchor.at(at);
            return AddonEmitters.start(particleId, bound ? entity : null,
                bound ? new BoundAnchor(entity, animator, models, locator) : () -> left,
                animator.environment()::query, preEffectScript);
        }

        ParticleOptions options = BedrockParticles.vanilla(particleId);
        if (options == null) {
            ClientEntityDefinition definition = animator.definition();
            if (definition.mapsEffectTo(particleId)) {
                models.converted().pack().gaps().unsupported("particle " + particleId);
            } else {
                models.converted().pack().gaps().undeclared("particle effect " + particleId
                    + ", which the client entity " + definition.identifier() + " does not map");
            }
            return AddonEmitters.NOTHING;
        }
        entity.level().addParticle(options, at.x, at.y, at.z, 0, 0, 0);
        return AddonEmitters.NOTHING;
    }

    /**
     * Where the effect is born: the locator where the drawn model puts it, else the entity's feet.
     *
     * The model is the one the entity's first pass draws, since a render controller may pick another
     * geometry than the one the queries read. The locator is carried through its bone's pose and
     * then through the space the renderer draws the model in, which turns it with the body and
     * scales it with the entity, so the point lands where the drawn model shows it.
     */
    private static AddonEmitters.Anchor anchor(Entity entity, EntityAnimator animator, AddonModels models,
        String locator) {
        Vec3 feet = entity.position();
        List<AddonModels.Pass> passes = locator == null ? List.of() : models.resolve(animator);
        Matrix4f placed = passes.isEmpty() ? null
            : BedrockModelRenderer.locatorOf(passes.get(0).geometry(), animator, locator);
        if (placed == null) return AddonEmitters.Anchor.at(feet);

        PoseStack modelSpace = new PoseStack();
        AddonEntityRenderer.applyModelSpace(modelSpace,
            entity instanceof LivingEntity living ? living.yBodyRot : entity.getYRot(),
            entity instanceof AddonEntity addon ? AddonEntityRenderer.drawnScale(addon, animator) : animator.scale());
        return AddonEmitters.Anchor.atLocator(feet, modelSpace.last().pose().mul(placed),
            animator.posedAt() * 20f);
    }

    /**
     * The anchor of a bound emitter, worked out again only once the entity ticked, moved or turned or
     * its animator posed again. Every particle of the emitter asks for it each tick, and working it
     * out resolves the entity's render passes and poses the locator.
     */
    private static final class BoundAnchor implements Supplier<AddonEmitters.Anchor> {
        private final Entity entity;
        private final EntityAnimator animator;
        private final AddonModels models;
        private final String locator;
        private AddonEmitters.Anchor last;
        private int tickCount;
        private int poses;
        private Vec3 feet;
        private float yaw;

        BoundAnchor(Entity entity, EntityAnimator animator, AddonModels models, String locator) {
            this.entity = entity;
            this.animator = animator;
            this.models = models;
            this.locator = locator;
        }

        @Override
        public AddonEmitters.Anchor get() {
            float yawNow = entity instanceof LivingEntity living ? living.yBodyRot : entity.getYRot();
            if (last == null || tickCount != entity.tickCount || poses != animator.poses()
                || feet != entity.position() || yaw != yawNow) {
                last = anchor(entity, animator, models, locator);
                tickCount = entity.tickCount;
                poses = animator.poses();
                feet = entity.position();
                yaw = yawNow;
            }
            return last;
        }
    }
}
