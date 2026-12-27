package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.Archives;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackSet;
import at.ioexception.mcaddon.resource.AddonSet;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What this process has registered from add-ons. It only grows.
 *
 * Every writer skips an id its registry already holds and binds the definition of the set being
 * registered to the object already there, so registering a set twice, or a set that overlaps one
 * registered earlier, adds only what is new. Startup goes through here as well, so the path an
 * add-on takes into a registry is the same whether the registries are frozen or not.
 */
public final class AddonRegistry {
    /** The shape every object was built with, by its kind and identifier. */
    private static final Map<String, Shape> BUILT = new HashMap<>();

    /** The packs of every archive registered in this process, by the archive's digest. */
    private static final Map<String, List<BedrockPack>> ARCHIVES = new LinkedHashMap<>();

    /**
     * Every entity type, block, item and particle type an add-on has registered in this process, by
     * registry. A block's own item is among the items.
     */
    private static final Map<ResourceKey<? extends Registry<?>>, Set<Identifier>> REGISTERED = Map.of(
        Registries.PARTICLE_TYPE, ConcurrentHashMap.newKeySet(),
        Registries.ENTITY_TYPE, ConcurrentHashMap.newKeySet(),
        Registries.BLOCK, ConcurrentHashMap.newKeySet(),
        Registries.ITEM, ConcurrentHashMap.newKeySet());

    private AddonRegistry() {
    }

    /**
     * What an object is built from that nothing can change once it exists: an entity type's
     * population and size, a block's whole definition and an item's whole set of components.
     *
     * Two definitions of one identifier with the same shape can share the object registered for
     * the first, and two with different shapes cannot.
     *
     * @param addOn  the name of the add-on declaring it, which is what a player is told
     * @param synced what a client and a server sharing the object must agree on, such as a block's
     *               states, whose count and order decide the id of every block state after it
     */
    public record Shape(String kind, String identifier, String addOn, String built, String synced) {
        String key() {
            return kind + " " + identifier;
        }

        /**
         * One digest of what `shapes` sync, the same for the same shapes in any order, which a
         * server sends per archive and a client compares with its own reading of that archive.
         */
        public static String digest(Collection<Shape> shapes) {
            MessageDigest sha256 = Archives.digest();
            shapes.stream().sorted(Comparator.comparing(Shape::key))
                .forEach(shape -> sha256.update((shape.key() + "\t" + shape.synced() + "\n")
                    .getBytes(StandardCharsets.UTF_8)));
            return HexFormat.of().formatHex(sha256.digest());
        }
    }

    /** The digest of what the objects `packs` declare sync, as {@link Shape#digest} works it out. */
    public static String syncedDigest(PackSet packs) {
        return Shape.digest(shapes(packs).toList());
    }

    /** Remembers the shape of an object a writer has just built and registered. */
    static void built(Shape shape) {
        BUILT.putIfAbsent(shape.key(), shape);
    }

    /**
     * The add-on in `packs` declaring an object this process has already registered with another
     * shape, or nothing when every object it shares with what is registered can be bound to it.
     */
    public static Optional<String> conflict(PackSet packs) {
        return clashes(packs).map(Shape::addOn).findFirst();
    }

    /**
     * The entry of `addons/` behind `installed` whose object is the registered one that `packs`
     * conflicts with. Nothing when the registered object came from no installed add-on, so a restart
     * alone gets it out of the way.
     */
    public static Optional<String> inTheWay(PackSet packs, PackSet installed) {
        Set<String> clashing = clashes(packs).map(Shape::key).collect(Collectors.toSet());
        // An add-on's packs shape its objects together, such as a spawn rule an entity's population.
        return installed.packs().stream()
            .collect(Collectors.groupingBy(BedrockPack::origin, LinkedHashMap::new, Collectors.toList()))
            .entrySet().stream()
            .filter(addOn -> shapes(new PackSet(addOn.getValue(), List.of())).anyMatch(shape ->
                clashing.contains(shape.key()) && BUILT.get(shape.key()).built().equals(shape.built())))
            .map(Map.Entry::getKey)
            .findFirst();
    }

    private static Stream<Shape> clashes(PackSet packs) {
        return shapes(packs)
            .filter(shape -> BUILT.containsKey(shape.key()) && !BUILT.get(shape.key()).built().equals(shape.built()));
    }

    private static Stream<Shape> shapes(PackSet packs) {
        return Stream.of(AddonEntities.shapes(packs), AddonBlocks.shapes(packs), AddonItems.shapes(packs))
            .flatMap(List::stream);
    }

    /**
     * The packs of every archive this process has registered, by digest, in the order they were
     * registered. A server has to be able to hand every one of them out, because Fabric's registry
     * sync names every entry they added.
     */
    public static synchronized Map<String, List<BedrockPack>> archives() {
        return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(ARCHIVES));
    }

    /** Whether an add-on registered `id` into `registry`. */
    public static boolean registered(ResourceKey<? extends Registry<?>> registry, Identifier id) {
        Set<Identifier> ids = REGISTERED.get(registry);
        return ids != null && ids.contains(id);
    }

    /** The entity types, blocks, items and particle types a set declares. */
    public record Declared(Set<EntityType<?>> types, Set<Block> blocks, Set<Item> items,
        Set<? extends ParticleType<?>> particles) {
        /** Their identifiers, by the registry each is in. */
        public Map<ResourceKey<? extends Registry<?>>, Set<Identifier>> ids() {
            return Map.of(
                Registries.PARTICLE_TYPE, keys(BuiltInRegistries.PARTICLE_TYPE, particles),
                Registries.ENTITY_TYPE, keys(BuiltInRegistries.ENTITY_TYPE, types),
                Registries.BLOCK, keys(BuiltInRegistries.BLOCK, blocks),
                Registries.ITEM, keys(BuiltInRegistries.ITEM, items));
        }

        private static <T> Set<Identifier> keys(Registry<T> registry, Set<? extends T> values) {
            return values.stream().map(registry::getKey).collect(Collectors.toUnmodifiableSet());
        }
    }

    /** Returns what `set` declares, whether this call registered it or an earlier one did. */
    public static Declared ensureRegistered(AddonSet set) {
        Map<String, List<BedrockPack>> byArchive = set.packs().packs().stream()
            .filter(pack -> pack.archive() != null)
            .collect(Collectors.groupingBy(BedrockPack::archive, LinkedHashMap::new, Collectors.toList()));
        synchronized (AddonRegistry.class) {
            byArchive.forEach(ARCHIVES::putIfAbsent);
        }
        Set<EntityType<?>> types = new LinkedHashSet<>();
        Set<Block> blocks = new LinkedHashSet<>();
        Set<Item> items = new LinkedHashSet<>();
        Set<ParticleType<?>> particles = new LinkedHashSet<>();
        int entityTypes = BuiltInRegistries.ENTITY_TYPE.size();
        int itemCount = BuiltInRegistries.ITEM.size();
        int blockCount = BuiltInRegistries.BLOCK.size();
        int soundEvents = BuiltInRegistries.SOUND_EVENT.size();
        RegistryEdits.adding(() -> {
            AddonSounds.register(set.converted());
            types.addAll(AddonEntities.register(set));
            // Blocks before items: an item that places a block names it, so the block has to be in
            // the registry by the time the item asking for it is built.
            blocks.addAll(AddonBlocks.register(set.packs()));
            blocks.stream().map(Block::asItem).filter(item -> item != Items.AIR).forEach(items::add);
            items.addAll(AddonItems.register(set, types));
            particles.addAll(AddonParticles.register(set.converted()));
        });
        int[] added = {BuiltInRegistries.ENTITY_TYPE.size() - entityTypes, BuiltInRegistries.ITEM.size() - itemCount,
            BuiltInRegistries.BLOCK.size() - blockCount, BuiltInRegistries.SOUND_EVENT.size() - soundEvents};
        if (java.util.Arrays.stream(added).anyMatch(count -> count > 0)) {
            McAddon.LOGGER.info("Registered from add-ons: {} entity types, {} items, {} blocks, {} sound events.",
                added[0], added[1], added[2], added[3]);
        }
        Declared declared = new Declared(types, blocks, items, particles);
        declared.ids().forEach((registry, ids) -> REGISTERED.get(registry).addAll(ids));
        return declared;
    }
}
