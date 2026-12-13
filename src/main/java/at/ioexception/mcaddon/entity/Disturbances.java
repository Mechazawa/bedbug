package at.ioexception.mcaddon.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;

/**
 * What an add-on entity has noticed around it: the last vibration it heard, the last note block
 * played near it and the place it has reason to go and look at.
 *
 * The goals that walk to a suspicious place, hold still until nothing disturbs them or stay near
 * their owner unless a note block played ask about these.
 */
public final class Disturbances {
    /** How far a listener hears, which is the range Java gives its own sculk sensor. */
    private static final double VIBRATION_RANGE = 8;

    /** How fast something has to be going along the ground before it is worth hearing. */
    private static final double VIBRATION_SPEED = 0.003;

    /** Seconds after which a listener stops telling the drawing side about the last thing it heard. */
    private static final double VIBRATION_MEMORY = 10;

    /** How far a played note block is heard, the range Java's allay listens over. */
    private static final double NOTE_EARSHOT = 16;

    private final AddonEntity owner;

    /** Where the entity was last hurt from or heard something, the one place it has reason to go and see. */
    private BlockPos place;

    /** The entity's own age at which it last heard something, or negative while it has heard nothing. */
    private int heardAt = -1;

    /** The tick a place last became suspicious, which `behavior.dig` may count as a disturbance. */
    private int suspectedAt = -1;

    /** The entity's own age at which it last heard a note block play, or negative while it has not. */
    private int heardNoteAt = -1;

    Disturbances(AddonEntity owner) {
        this.owner = owner;
    }

    /**
     * Notices something moving nearby, which is what a listener hears as a vibration.
     *
     * Java raises vibrations through a listener registered on the level, which belongs to the two
     * mobs written to carry one. What any entity can hear is the thing those vibrations come from:
     * another entity moving within earshot. `minecraft:suspect_tracking` keeps where it came from,
     * which the behaviour that investigates a suspicious place then walks to, and
     * `minecraft:vibration_listener` publishes how long ago it was for the pack to draw.
     */
    final void listen() {
        boolean listens = owner.components().has("minecraft:vibration_listener");
        boolean remembers = owner.components().has("minecraft:suspect_tracking");
        if (!listens && !remembers) return;

        LivingEntity heard = owner.level().getEntitiesOfClass(LivingEntity.class,
                owner.getBoundingBox().inflate(VIBRATION_RANGE)).stream()
            .filter(other -> other != owner)
            .filter(other -> other.getDeltaMovement().horizontalDistanceSqr() > VIBRATION_SPEED)
            .min(Comparator.comparingDouble(owner::distanceToSqr))
            .orElse(null);
        if (heard != null) {
            heardAt = owner.tickCount;
            if (remembers) {
                place = heard.blockPosition();
                suspectedAt = owner.tickCount;
            }
        }
        if (!listens || heardAt < 0) return;

        double since = (owner.tickCount - heardAt) / (double) Goals.TICKS_PER_SECOND;
        if (since <= VIBRATION_MEMORY) owner.setValue("time_since_last_vibration_detection", since);
    }

    /** Lets every add-on entity within earshot of a played note block hear it. */
    static void hearNoteBlock(ServerLevel level, Vec3 where) {
        level.getEntitiesOfClass(AddonEntity.class,
                AABB.ofSize(where, NOTE_EARSHOT * 2, NOTE_EARSHOT * 2, NOTE_EARSHOT * 2))
            .forEach(heard -> heard.disturbances().heardNoteAt = heard.tickCount);
    }

    /** Makes the place a hit came from suspicious. */
    final void hurtFrom(Entity attacker) {
        place = attacker.blockPosition();
        suspectedAt = owner.tickCount;
    }

    /** Where something last hurt the entity from or was heard, or null while nothing has. */
    public BlockPos place() {
        return place;
    }

    /** Clears the place, so an entity that has been to look does not keep going back. */
    public void forget() {
        place = null;
    }

    /** Ticks since a note block was last heard playing, or a huge number while none has been. */
    public int sinceNoteBlock() {
        return heardNoteAt < 0 ? Integer.MAX_VALUE : owner.tickCount - heardNoteAt;
    }

    /** Ticks since a vibration was last heard, or a huge number while none has been. */
    public int sinceVibration() {
        return heardAt < 0 ? Integer.MAX_VALUE : owner.tickCount - heardAt;
    }

    /** Ticks since a suspicious place was last found, or a huge number while none has been. */
    public int sinceSuspicion() {
        return suspectedAt < 0 ? Integer.MAX_VALUE : owner.tickCount - suspectedAt;
    }
}
