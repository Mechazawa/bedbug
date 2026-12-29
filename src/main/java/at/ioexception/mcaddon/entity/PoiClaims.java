package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.state.PropertyVector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * The tickets an add-on entity holds in Java's point of interest manager, kept in its saved values so
 * a claim outlasts a restart.
 */
final class PoiClaims {
    /** How far Java's villager looks for a point of interest to claim, as `AcquirePoi` does. */
    private static final int SEARCH_RADIUS = 48;
    static final String HOME = "dweller_home";
    static final String MEETING = "dweller_meeting";
    static final String JOB_SITE = "dweller_job_site";

    private final AddonEntity owner;

    PoiClaims(AddonEntity owner) {
        this.owner = owner;
    }

    /** Takes a ticket on the nearest free place of this kind, unless the one held under `key` stands. */
    void take(ServerLevel level, String key, Predicate<Holder<PoiType>> kind) {
        BlockPos held = claimed(key);
        if (held != null && level.getPoiManager().exists(held, kind)) return;

        level.getPoiManager().findClosest(kind, owner.blockPosition(), SEARCH_RADIUS, PoiManager.Occupancy.HAS_SPACE)
            .flatMap(nearest -> level.getPoiManager().take(kind, (type, at) -> at.equals(nearest), nearest, 1))
            .ifPresent(at -> {
                owner.setValue(key, new PropertyVector(at.getX(), at.getY(), at.getZ()));
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, owner.getX(), owner.getEyeY() + 0.5, owner.getZ(),
                    5, 0.3, 0.3, 0.3, 0);
            });
    }

    /** The bed the entity claimed, or null. */
    BlockPos home() {
        return claimed(HOME);
    }

    /** The job site the entity claimed, or null. */
    BlockPos jobSite() {
        return claimed(JOB_SITE);
    }

    /** Gives back every ticket the entity holds, as Java's villager does when it dies. */
    void release() {
        if (!(owner.level() instanceof ServerLevel level)) return;

        List.of(HOME, MEETING, JOB_SITE).stream().map(this::claimed).filter(Objects::nonNull)
            .forEach(at -> level.getPoiManager().release(at));
    }

    private BlockPos claimed(String key) {
        return owner.value(key) instanceof PropertyVector at ? BlockPos.containing(at.x(), at.y(), at.z()) : null;
    }
}
