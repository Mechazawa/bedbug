package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.ServerEntityDefinition;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The components an entity carries: its definition's top level and the component groups that are on.
 *
 * Bedrock reads a component from that live set wherever it was written, so {@link #live} and the
 * reads built on it are the default. {@link #topLevel} ignores which groups are on, for the few reads
 * that compare against the top level on purpose. Only {@link AddonEntity} changes the set, through
 * its own `changeGroups`, `restoreGroups` and `mirrorGroups`, because each change has follow-up steps.
 */
public final class EntityComponents {
    private final ServerEntityDefinition definition;
    private final Set<String> groups = new LinkedHashSet<>();
    /**
     * Each component the groups that are on carry as an object, from the first group carrying it,
     * built on the first read after the set changes. Entities read their components many times a tick.
     */
    private volatile Map<String, JsonObject> grouped;
    private volatile Set<String> families;
    /** The records {@link #typed} built from the set as it stands, dropped with every change. */
    private volatile Map<Class<?>, Optional<?>> records = new ConcurrentHashMap<>();

    /** A definition of null carries nothing, which is what an entity no pack describes answers. */
    public EntityComponents(ServerEntityDefinition definition) {
        this.definition = definition;
    }

    /**
     * The body of a component the entity carries now, or null where it carries none.
     *
     * A live group outranks the top level, which is how a pack says the entity has changed rather
     * than gained something: a camel sitting has a shorter `minecraft:collision_box` than the one on
     * the entity, and a mooshroom's `minecraft:variant` is restated per colour.
     */
    public JsonObject live(String component) {
        if (definition == null) return null;

        JsonObject fromGroup = grouped().get(component);
        return fromGroup != null ? fromGroup : definition.components().get(component);
    }

    public boolean has(String component) {
        return live(component) != null;
    }

    public String text(String component, String field) {
        JsonObject body = live(component);
        return body == null ? null : Json.text(body, field, null);
    }

    /** A field of a live component as a number; a range is its middle and a boolean one or nothing. */
    public double number(String component, String field, double fallback) {
        return Json.number(live(component), field, fallback);
    }

    public boolean flag(String component, String field, boolean fallback) {
        return Json.flag(live(component), field, fallback);
    }

    /** A list field of a live component, empty where the entity carries none. */
    public List<JsonElement> list(String component, String field) {
        return Json.list(live(component), field);
    }

    /**
     * The record `read` builds from the live set, or null where it builds none. A record is a
     * function of the live set alone, so it is built once and kept until a group goes on or off.
     */
    <T> T typed(Class<T> kind, Function<EntityComponents, T> read) {
        Map<Class<?>, Optional<?>> built = records;
        Optional<?> held = built.get(kind);
        if (held == null) {
            held = Optional.ofNullable(read.apply(this));
            built.put(kind, held);
        }
        return kind.cast(held.orElse(null));
    }

    /** The families the live `minecraft:type_family` names, which a group changes as a job does. */
    public Set<String> families() {
        Set<String> known = families;
        if (known != null) return known;

        synchronized (this) {
            if (families == null) {
                Set<String> named = list("minecraft:type_family", "family").stream()
                    .filter(JsonElement::isJsonPrimitive)
                    .map(JsonElement::getAsString)
                    .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
                families = Collections.unmodifiableSet(named);
            }
            return families;
        }
    }

    /** The names of every component the entity carries now, the top level first. */
    public Set<String> names() {
        if (definition == null) return Set.of();

        Set<String> names = new LinkedHashSet<>(definition.components().keySet());
        liveGroups().forEach(group -> names.addAll(group.keySet()));
        return names;
    }

    /** The component groups that are on, in the order they came on. */
    public Set<String> groups() {
        return Collections.unmodifiableSet(groups);
    }

    /** Every component group the definition declares, on or off. */
    public Set<String> declaredGroups() {
        return definition == null ? Set.of() : definition.componentGroups().keySet();
    }

    /** Whether the definition names the component anywhere, at the top level or in any group. */
    public boolean mentions(String component) {
        return definition != null && (definition.components().containsKey(component)
            || definition.componentGroups().values().stream().anyMatch(group -> group.has(component)));
    }

    /** The body the definition's top level states, whichever groups are on. */
    public JsonObject topLevel(String component) {
        return definition == null ? null : definition.components().get(component);
    }

    /**
     * Puts the set to exactly the declared groups the test holds for.
     *
     * @return whether the set changed
     */
    synchronized boolean replace(Predicate<String> on) {
        Set<String> next = new LinkedHashSet<>();
        declaredGroups().stream().filter(on).forEach(next::add);
        if (next.equals(groups)) return false;

        groups.clear();
        groups.addAll(next);
        grouped = null;
        families = null;
        records = new ConcurrentHashMap<>();
        return true;
    }

    /** Swaps groups out and in, and answers the components the added groups bring, in order. */
    synchronized List<Map.Entry<String, JsonElement>> change(Collection<String> added, Collection<String> removed) {
        groups.removeAll(removed);
        groups.addAll(added);
        grouped = null;
        families = null;
        records = new ConcurrentHashMap<>();
        if (definition == null) return List.of();

        return added.stream()
            .map(definition.componentGroups()::get)
            .filter(Objects::nonNull)
            .flatMap(group -> group.entrySet().stream())
            .toList();
    }

    private Map<String, JsonObject> grouped() {
        Map<String, JsonObject> built = grouped;
        if (built != null) return built;

        synchronized (this) {
            if (grouped == null) {
                Map<String, JsonObject> next = new HashMap<>();
                liveGroups().forEach(group -> group.entrySet().stream()
                    .filter(entry -> entry.getValue().isJsonObject())
                    .forEach(entry -> next.putIfAbsent(entry.getKey(), entry.getValue().getAsJsonObject())));
                grouped = next;
            }
            return grouped;
        }
    }

    private java.util.stream.Stream<JsonObject> liveGroups() {
        return groups.stream().map(definition.componentGroups()::get).filter(Objects::nonNull);
    }
}
