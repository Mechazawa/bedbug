package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.server.Dialogues;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Which add-ons answer on this side now.
 *
 * The registries hold every add-on this process has registered and never let go of one. The active
 * set is what the game is offered of them: the converted packs in the pack repository, the items in
 * the creative tabs, the music, fogs, camera presets, dialogue scenes, settings and brewing a pack
 * declares, and, on a client, the models it draws with. A registered add-on outside the active set is dormant:
 * its entries stay where they are with the last definitions bound to them, and nothing offers them.
 *
 * A server's active set is what its world's add-on list turns on of the ones installed beside it. A
 * client's is the home set until it opens a world or joins a server, the world's or the server's
 * set while it plays there, and the home set again once it leaves.
 *
 * The home set is the installed set less the add-ons new worlds leave off (`ConvertedPack.onInNewWorlds`).
 * Create World loads its data packs from the active set as it opens, so a home set matching what a
 * new world plays lets it open with no reload, and a saved world turning those add-ons on activates
 * them as it opens, as it would any other set of its own. Every installed add-on is registered at
 * startup all the same, so playing one later registers nothing after the freeze.
 */
public final class ActiveAddons {
    /** The registries an add-on may leave a dormant entry in. */
    private static final Map<ResourceKey<? extends Registry<?>>, Registry<?>> ADDED_TO = Map.of(
        Registries.ENTITY_TYPE, BuiltInRegistries.ENTITY_TYPE,
        Registries.BLOCK, BuiltInRegistries.BLOCK,
        Registries.ITEM, BuiltInRegistries.ITEM,
        Registries.PARTICLE_TYPE, BuiltInRegistries.PARTICLE_TYPE);

    private static final List<Consumer<AddonSet>> LISTENERS = new ArrayList<>();

    private static AddonSet installed = AddonSet.EMPTY;
    private static AddonSet home = AddonSet.EMPTY;
    private static AddonSet active = AddonSet.EMPTY;
    private static WorldAddonList world = new WorldAddonList(List.of());
    /**
     * The entity types, blocks, items and particle types the active set declares, by registry. Read by the resource
     * reload's worker threads and the network threads while the client thread may activate another set.
     */
    private static volatile Map<ResourceKey<? extends Registry<?>>, Set<Identifier>> activeIds = Map.of();

    private ActiveAddons() {
    }

    /** The add-ons found in `addons/` at startup, and the ones installed since. */
    public static AddonSet installed() {
        return installed;
    }

    /** What a client plays outside a world. It is the installed set itself where new worlds leave nothing off. */
    public static AddonSet home() {
        return home;
    }

    public static AddonSet active() {
        return active;
    }

    /**
     * Every add-on in the game: the installed ones, then the ones a server handed over for this
     * visit, each once.
     */
    public static List<ConvertedPack> loaded() {
        Map<java.nio.file.Path, ConvertedPack> every = new LinkedHashMap<>();
        java.util.stream.Stream.concat(installed.converted().stream(), active.converted().stream())
            .forEach(converted -> every.putIfAbsent(converted.root(), converted));
        return List.copyOf(every.values());
    }

    /** What every add-on in the game asked for and did not get, together with what no add-on can be held to. */
    public static GapReport gaps() {
        return GapReport.sum(java.util.stream.Stream.concat(
                loaded().stream().flatMap(addon -> addon.packs().stream()).map(BedrockPack::gaps),
                java.util.stream.Stream.of(GapReport.SHARED))
            .toList());
    }

    /** The add-on list of the world a server in this process opened last. */
    public static WorldAddonList world() {
        return world;
    }

    /** Plays the add-ons a world's list turns on, activating them unless they already answer. */
    public static void open(WorldAddonList list) {
        world = list;
        AddonSet set = list.resolve(installed);
        if (!isActive(set)) activate(set);
    }

    /** Makes the add-ons found at startup the installed set, registers all of them and plays the home set. */
    public static void install(AddonSet set) {
        installed = set;
        home = homeOf(set);
        AddonRegistry.ensureRegistered(set);
        activate(home);
    }

    private static AddonSet homeOf(AddonSet set) {
        return set.converted().stream().allMatch(ConvertedPack::onInNewWorlds)
            ? set : set.only(ConvertedPack::onInNewWorlds);
    }

    /**
     * Adds add-ons installed while the game runs to the installed set and registers them. They are
     * played at once where the home set is the one that answers and they belong to it, and wait for
     * the next world otherwise. True when the active set changed.
     */
    public static boolean add(AddonSet added) {
        boolean playing = isActive(home);
        installed = installed.plus(added);
        AddonSet grown = homeOf(installed);
        AddonRegistry.ensureRegistered(added);
        if (rootsOf(grown).equals(rootsOf(home))) return false;
        home = grown;
        if (!playing) return false;
        activate(home);
        return true;
    }

    /**
     * Makes `set` the one that answers, registering whatever of it is not registered yet.
     *
     * An entry a previous set registered and this one does not carry stays registered and goes
     * dormant. One both carry is bound to this set's definition.
     */
    public static void activate(AddonSet set) {
        active = set;
        at.ioexception.mcaddon.pack.PackSettings.read(set.packs());
        AddonRegistry.Declared declared = AddonRegistry.ensureRegistered(set);
        activeIds = declared.ids();
        AddonSounds.readMusic(set.converted());
        AddonSounds.readVoices(set.converted());
        AddonSounds.readRanges(set.converted());
        AddonSounds.readEvents(set.converted(), AddonItems.swingEvents());
        AddonFogs.register(set.converted());
        AddonAimAssist.register(set.packs());
        AddonCameras.register(set.packs());
        Dialogues.read(set);
        AddonCreativeTab.show(set.packs(), declared.items());
        LISTENERS.forEach(listener -> listener.accept(set));
    }

    /** Whether `id` names an entry an add-on registered into `registry` that the active set does not carry. */
    public static boolean isDormant(ResourceKey<? extends Registry<?>> registry, Identifier id) {
        return AddonRegistry.registered(registry, id) && !activeIds.getOrDefault(registry, Set.of()).contains(id);
    }

    /**
     * `lookup` without the dormant entries of the registries an add-on adds to, asked as
     * each element is read, so the lookup follows every later activation. The game reads its command
     * arguments through a lookup filtered this way, which is how a dormant id is neither suggested
     * nor accepted, and loads structure templates through one, which places a dormant block as air.
     */
    @SuppressWarnings("unchecked")
    public static <T> HolderLookup.RegistryLookup<T> withoutDormant(HolderLookup.RegistryLookup<T> lookup) {
        ResourceKey<? extends Registry<?>> registry = lookup.key();
        Registry<T> builtIn = (Registry<T>) ADDED_TO.get(registry);
        return builtIn == null ? lookup : lookup.filterElements(value -> !isDormant(registry, builtIn.getKey(value)));
    }

    /** Whether `set` carries the same converted add-ons as the active set, whichever object holds them. */
    public static boolean isActive(AddonSet set) {
        return rootsOf(set).equals(rootsOf(active));
    }

    /** Whether the active set carries the add-on converted to `namespace`. */
    public static boolean isActive(String namespace) {
        return active.converted().stream().anyMatch(one -> one.namespace().equals(namespace));
    }

    private static List<java.nio.file.Path> rootsOf(AddonSet set) {
        return set.converted().stream().map(at.ioexception.mcaddon.convert.ConvertedPack::root).toList();
    }

    /** Runs after every activation, which is how the drawing side follows the active set. */
    public static void onActivate(Consumer<AddonSet> listener) {
        LISTENERS.add(listener);
    }
}
