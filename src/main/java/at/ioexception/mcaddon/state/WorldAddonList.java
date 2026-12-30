package at.ioexception.mcaddon.state;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Which add-ons a world plays with, kept in `data/mcaddon-addons.json` inside the world.
 *
 * An installed add-on the list does not name is off, as in Bedrock, so an add-on installed after a
 * world was made stays out of it. A client asks the player about such an add-on before the world
 * opens, unless the add-on is one that new worlds leave off. A dedicated server writes it into the
 * list as off, where its operator can turn it on. A listed add-on that is no longer
 * installed stays in the list, so
 * installing it again restores its choice.
 *
 * `bedrockForVanilla` lets the game's own mobs act as they do in Bedrock where no add-on asks for
 * it, such as a cured villager keeping its job. It is off unless the world's list turns it on.
 */
public record WorldAddonList(List<Entry> addons, boolean bedrockForVanilla) {
    private static final int FORMAT = 1;
    private static final Gson GSON = new Gson();

    public record Entry(UUID uuid, String name, boolean on) {}

    public WorldAddonList {
        addons = List.copyOf(addons);
    }

    public WorldAddonList(List<Entry> addons) {
        this(addons, false);
    }

    private static Path fileOf(Path world) {
        return world.resolve("data").resolve("mcaddon-addons.json");
    }

    /** The list of a world, or empty for a world that has none or whose file cannot be read. */
    public static Optional<WorldAddonList> read(Path world) {
        Path file = fileOf(world);
        if (!Files.isRegularFile(file)) return Optional.empty();

        try {
            JsonObject root = Json.parseObject(file);
            List<Entry> entries = Json.list(root, "addons").stream()
                .map(element -> entryOf(file, element))
                .flatMap(Optional::stream)
                .toList();
            return Optional.of(new WorldAddonList(entries,
                Json.bool(root, "bedrock_for_vanilla", false)));
        } catch (IOException | RuntimeException error) {
            McAddon.LOGGER.error("Could not read {}; treating the world as having no add-on list.", file, error);
            return Optional.empty();
        }
    }

    /** One entry of the list, or empty for one that cannot be read, which is left out with the rest kept. */
    private static Optional<Entry> entryOf(Path file, JsonElement element) {
        try {
            JsonObject entry = element.getAsJsonObject();
            return Optional.of(new Entry(UUID.fromString(Json.text(entry, "uuid", "")),
                Json.text(entry, "name", ""), Json.bool(entry, "on", false)));
        } catch (RuntimeException unreadable) {
            McAddon.LOGGER.warn("Leaving out an entry of {} that cannot be read: {}", file, element);
            return Optional.empty();
        }
    }

    /**
     * The list a world opens with: its own, else `chosen`, the one picked for it while it was being
     * created, else the defaults of `fallback`. Each add-on of `named` that the world's own list does
     * not name is added to it as off, which keeps it off and puts it in the file for a server's
     * operator to turn on. A client names none there, as it asks the player about such an add-on
     * before the world opens. The list is written back into the world once it names an add-on or
     * turns Bedrock behaviour for vanilla on, so a game with no add-on installed leaves its worlds as
     * it found them unless the player chose something for them.
     */
    public static WorldAddonList open(Path world, Supplier<Optional<WorldAddonList>> chosen, AddonSet fallback,
                                      AddonSet named) {
        WorldAddonList list = read(world).map(own -> own.naming(named)).or(chosen)
            .orElseGet(() -> defaults(fallback));
        if (!list.addons.isEmpty() || list.bedrockForVanilla) list.write(world);
        return list;
    }

    /** Every installed add-on, each on as `ConvertedPack.onInNewWorlds` says, for a world that has no list yet. */
    public static WorldAddonList defaults(AddonSet installed) {
        return new WorldAddonList(installed.converted().stream()
            .map(one -> new Entry(one.pack().manifest().uuid(), one.displayName(), one.onInNewWorlds()))
            .toList());
    }

    public void write(Path world) {
        JsonArray entries = new JsonArray();
        addons.forEach(entry -> {
            JsonObject json = new JsonObject();
            json.addProperty("uuid", entry.uuid().toString());
            json.addProperty("name", entry.name());
            json.addProperty("on", entry.on());
            entries.add(json);
        });
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        root.add("addons", entries);
        root.addProperty("bedrock_for_vanilla", bedrockForVanilla);

        // Written beside the file and moved over it, so a game ending mid-write leaves the old list whole.
        Path file = fileOf(world);
        Path written = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(written, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(written, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException error) {
            McAddon.LOGGER.error("Could not write {}.", file, error);
        }
    }

    /** This list with one add-on set on or off; an add-on it does not name is appended under an empty name. */
    public WorldAddonList with(UUID uuid, boolean on) {
        List<Entry> changed = new ArrayList<>(addons);
        int index = changed.stream().map(Entry::uuid).toList().indexOf(uuid);
        if (index < 0) {
            changed.add(new Entry(uuid, "", on));
        } else {
            changed.set(index, new Entry(uuid, changed.get(index).name(), on));
        }
        return new WorldAddonList(changed, bedrockForVanilla);
    }

    public WorldAddonList withBedrockForVanilla(boolean on) {
        return new WorldAddonList(addons, on);
    }

    /** Whether this list has the add-on carrying a pack of this uuid on. */
    public boolean plays(UUID uuid) {
        return addons.stream().anyMatch(entry -> entry.uuid().equals(uuid) && entry.on());
    }

    /** This list with every installed add-on it does not name added as off, which is what it already means. */
    public WorldAddonList naming(AddonSet installed) {
        List<Entry> named = new ArrayList<>(addons);
        installed.converted().stream()
            .map(one -> new Entry(one.pack().manifest().uuid(), one.displayName(), false))
            .filter(added -> addons.stream().noneMatch(entry -> entry.uuid().equals(added.uuid())))
            .forEach(named::add);
        return new WorldAddonList(named, bedrockForVanilla);
    }

    /**
     * This list with each installed add-on it does not name yet added as off, or empty when every
     * add-on it does not name is one that new worlds leave off: what a player is asked about before
     * a saved world opens.
     */
    public Optional<WorldAddonList> withNewcomers(AddonSet installed) {
        boolean newcomer = installed.converted().stream()
            .filter(at.ioexception.mcaddon.convert.ConvertedPack::onInNewWorlds)
            .map(one -> one.pack().manifest().uuid())
            .anyMatch(uuid -> addons.stream().noneMatch(entry -> entry.uuid().equals(uuid)));
        return newcomer ? Optional.of(naming(installed)) : Optional.empty();
    }

    /** Whether this list names the add-on carrying a pack of this uuid and has it off. */
    public boolean turnsOff(UUID uuid) {
        return addons.stream().anyMatch(entry -> entry.uuid().equals(uuid) && !entry.on());
    }

    /** The installed set cut down to the add-ons this list names as on. */
    public AddonSet resolve(AddonSet installed) {
        Set<UUID> on = addons.stream().filter(Entry::on).map(Entry::uuid).collect(Collectors.toSet());
        return installed.only(one -> on.contains(one.pack().manifest().uuid()));
    }
}
