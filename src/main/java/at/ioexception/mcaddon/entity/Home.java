package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.state.PropertyVector;
import at.ioexception.mcaddon.util.Json;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;

import java.util.Set;

/**
 * Where an add-on entity is held, which `minecraft:home` and `minecraft:dweller` both state as a
 * radius.
 *
 * Both say the entity belongs somewhere rather than wandering, and Bedrock brings either in with the
 * group that gives the entity its place: a villager is a dweller of the village it took a job in. So
 * the centre is wherever the entity stands as the group arrives, and it wanders again once the group
 * has gone. A place it already has is left alone, because walking away from home is not the same as
 * moving house.
 */
public final class Home {
    /** The value the home `minecraft:home` saves is kept under, which a chunk written out keeps. */
    private static final String SAVED = "home_position";

    private final AddonEntity owner;
    /** Whether the entity stands in a level, which it does not while it is being built. */
    private boolean placed;

    Home(AddonEntity owner) {
        this.owner = owner;
    }

    /** The entity has been put into a level or taken out of one, and is held as soon as it stands in one. */
    final void place(boolean placed) {
        this.placed = placed;
        if (placed && owner.definition() != null && !owner.level().isClientSide()) hold();
    }

    /** Holds the entity to the place its live components name, or lets it go where they name none. */
    final void hold() {
        // The entity is built before it is put anywhere, and a centre taken then is the world's origin.
        if (!placed) return;

        EntityComponents components = owner.components();
        if (components.has("minecraft:home") && position() == null) {
            BlockPos at = owner.blockPosition();
            owner.setValue(SAVED, new PropertyVector(at.getX(), at.getY(), at.getZ()));
        }

        String component = components.has("minecraft:home") ? "minecraft:home"
            : components.has("minecraft:dweller") ? "minecraft:dweller" : null;
        // `restriction_type` is `none` unless the pack says otherwise, which keeps a home without
        // holding the entity to it: Mojang writes an empty `minecraft:home` on entities whose events
        // only need somewhere to remember.
        if (component != null && component.equals("minecraft:home")
            && ("none".equals(Json.text(components.live("minecraft:home"), "restriction_type", "none"))
                || !blockStands())) {
            component = null;
        }
        if (component == null) {
            PlatformMobs.clearHome(owner);
            return;
        }
        if (PlatformMobs.hasHome(owner)) return;

        BlockPos centre = component.equals("minecraft:home") ? position() : owner.blockPosition();
        PlatformMobs.setHome(owner, centre, Math.max(1, (int) components.number(component, "restriction_radius", 16)));
    }

    /**
     * Where `minecraft:home` saved the entity's home: where it stood as the component arrived, which
     * is where it was spawned when the component is there from the start. Null with no home saved.
     */
    public BlockPos position() {
        return owner.value(SAVED) instanceof PropertyVector at ? BlockPos.containing(at.x(), at.y(), at.z()) : null;
    }

    /**
     * Whether a block `home_block_list` names stands at the home, which holds whenever the list is
     * empty. The home restricts the entity only while one does.
     */
    private boolean blockStands() {
        Set<Block> homes = Goals.blocks(owner.components().live("minecraft:home"), "home_block_list");
        return homes.isEmpty() || homes.contains(owner.level().getBlockState(position()).getBlock());
    }
}
