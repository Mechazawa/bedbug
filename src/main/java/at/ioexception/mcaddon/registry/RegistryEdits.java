package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.mixin.MappedRegistryAccessor;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Adds entries to the built-in registries an add-on writes into, frozen or not.
 *
 * Fabric keeps the built-in registries open until every mod has initialised, so at startup this
 * only runs the registration. After the freeze each registry stays frozen to every other thread:
 * only the thread running the registration may write, and closing does what `MappedRegistry.freeze`
 * would have. Another thread freezes the built-in registries again whenever it builds a
 * `RegistryAccess`, as a client does when a login finishes, and a registry it found open would
 * refuse with "Tags already present before freezing". Nothing is ever removed and no raw id moves:
 * an entry added here is appended after every entry already there, so every id a client or a save
 * already holds stays what it was.
 */
public final class RegistryEdits {
    /** Every built-in registry an add-on's objects go into, the client's own included once it starts. */
    private static final List<Registry<?>> WRITTEN = new CopyOnWriteArrayList<>(List.of(
        BuiltInRegistries.SOUND_EVENT, BuiltInRegistries.PARTICLE_TYPE, BuiltInRegistries.ENTITY_TYPE,
        BuiltInRegistries.BLOCK, BuiltInRegistries.ITEM));

    /** The registries whose values ask for their holder as they are constructed. */
    private static final List<Registry<?>> INTRUSIVE = List.of(BuiltInRegistries.ENTITY_TYPE,
        BuiltInRegistries.BLOCK, BuiltInRegistries.ITEM);

    private static final ThreadLocal<Boolean> ADDING = ThreadLocal.withInitial(() -> false);

    private RegistryEdits() {
    }

    /**
     * Runs `registration` with every registry it may write into open.
     *
     * An `Item`, a `Block` or an `EntityType` built after the freeze throws inside its own
     * constructor unless it is built in here. A registry is frozen again even when the registration
     * throws, and one left holding a holder whose value was built and never registered refuses the
     * way `freeze` does, naming it.
     */
    public static void adding(Runnable registration) {
        if (ADDING.get()) {
            registration.run();
            return;
        }
        List<Opened> opened = WRITTEN.stream()
            .filter(registry -> ((MappedRegistryAccessor) registry).mcaddon$frozen())
            .map(Opened::open)
            .toList();
        //? if <26 {
        /*int states = net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.size();
        *///?}
        RuntimeException failure = null;
        ADDING.set(true);
        try {
            registration.run();
        } catch (RuntimeException error) {
            failure = error;
        } finally {
            ADDING.set(false);
        }
        for (Opened registry : opened) {
            IllegalStateException left = registry.close();
            if (left == null) continue;
            if (failure == null) {
                failure = left;
            } else {
                failure.addSuppressed(left);
            }
        }
        //? if <26 {
        /*// 26 has Fabric initialise every state as it is added; before that the client's tag step
        // does it for every state at once, so a block added here is ready before it is used.
        if (net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.size() != states) {
            net.minecraft.world.level.block.Blocks.rebuildCache();
        }
        *///?}
        if (failure != null) throw failure;
    }

    /**
     * Lets {@link #adding} write into one more registry. A client adds the registries of its own that
     * an add-on's renderers go into, which a dedicated server does not have.
     */
    public static void alsoWrites(Registry<?> registry) {
        if (!WRITTEN.contains(registry)) WRITTEN.add(registry);
    }

    /** Whether the calling thread may write into `registry` although it is frozen. */
    public static boolean writable(Registry<?> registry) {
        return ADDING.get() && WRITTEN.contains(registry);
    }

    /** One frozen registry the registering thread writes into, and what closing it has to put back. */
    private record Opened(Registry<?> registry, MappedRegistryAccessor fields, int size) {
        static Opened open(Registry<?> registry) {
            MappedRegistryAccessor fields = (MappedRegistryAccessor) registry;
            if (INTRUSIVE.contains(registry)) fields.mcaddon$setUnregisteredHolders(new IdentityHashMap<>());
            return new Opened(registry, fields, registry.size());
        }

        /** Closes the registry to writes again, and returns what refuses to be frozen, or null. */
        IllegalStateException close() {
            var unregistered = fields.mcaddon$unregisteredHolders();
            fields.mcaddon$setUnregisteredHolders(null);
            //? if >=26 {
            // A component lookup caches what it found per component type, and freezing is what
            // builds a new one; a holder added afterwards starts with no tags bound at all, where
            // every other holder was bound at the freeze, until the next tag step binds them again.
            // A registry that did not grow keeps both, because other threads may be reading them.
            if (registry.size() != size) {
                fields.mcaddon$setComponentLookup(
                    new net.minecraft.core.component.DataComponentLookup<>(fields.mcaddon$byId()));
                fields.mcaddon$refreshTagsInHolders();
            }
            //?}
            return unregistered == null || unregistered.isEmpty() ? null
                : new IllegalStateException(registry.key() + " was left holding values nobody registered: "
                    + unregistered.keySet());
        }
    }
}
