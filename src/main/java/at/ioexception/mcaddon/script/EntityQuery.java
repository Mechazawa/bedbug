package at.ioexception.mcaddon.script;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.state.AddonState;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/**
 * `EntityQueryOptions`, as one test per option the query carries.
 *
 * Every option the pack set becomes a test when the query is parsed, so an entity is measured
 * against what was asked and against nothing else.
 */
final class EntityQuery {
    private final List<Predicate<Entity>> tests = new ArrayList<>();
    private final AddonState state;
    private final BiFunction<String, String, Integer> scores;
    private final double[] location;
    private final double[] volume;
    private final Integer closest;
    private final Integer farthest;

    static EntityQuery parse(String json, AddonState state, BiFunction<String, String, Integer> scores) {
        return new EntityQuery(com.google.gson.JsonParser.parseString(json).getAsJsonObject(), state, scores);
    }

    private EntityQuery(JsonObject options, AddonState state, BiFunction<String, String, Integer> scores) {
        this.state = state;
        this.scores = scores;
        location = point(ScriptBridge.object(options, "location"));
        volume = point(ScriptBridge.object(options, "volume"));
        closest = integer(options, "closest");
        farthest = integer(options, "farthest");

        kinds(options);
        names(options);
        players(options);
        rotations(options);
        place(options);
        scores(options);
        properties(options);
    }

    boolean matches(Entity entity) {
        for (Predicate<Entity> test : tests) {
            if (!test.test(entity)) return false;
        }
        return true;
    }

    /** What the entity is: its registered type, and the Bedrock families that type belongs to. */
    private void kinds(JsonObject options) {
        String type = Json.text(options, "type", null);
        if (type != null) {
            String wanted = identifier(type);
            tests.add(entity -> typeId(entity).equals(wanted));
        }

        Set<String> excludeTypes = strings(options, "excludeTypes");
        if (!excludeTypes.isEmpty()) {
            Set<String> unwanted = new java.util.HashSet<>();
            excludeTypes.forEach(one -> unwanted.add(identifier(one)));
            tests.add(entity -> !unwanted.contains(typeId(entity)));
        }

        Set<String> families = strings(options, "families");
        if (!families.isEmpty()) {
            tests.add(entity -> at.ioexception.mcaddon.bedrock.behaviour.Families.of(entity)
                .containsAll(families));
        }

        Set<String> excludeFamilies = strings(options, "excludeFamilies");
        if (!excludeFamilies.isEmpty()) {
            tests.add(entity -> java.util.Collections.disjoint(
                at.ioexception.mcaddon.bedrock.behaviour.Families.of(entity), excludeFamilies));
        }
    }

    /** The name tag an entity shows, and the tags a pack put on it. */
    private void names(JsonObject options) {
        String name = Json.text(options, "name", null);
        if (name != null) tests.add(entity -> name.equals(nameOf(entity)));

        Set<String> excludeNames = strings(options, "excludeNames");
        if (!excludeNames.isEmpty()) tests.add(entity -> !excludeNames.contains(nameOf(entity)));

        Set<String> tags = strings(options, "tags");
        if (!tags.isEmpty()) tests.add(entity -> tags.stream().allMatch(tag -> tagged(entity, tag)));

        Set<String> excludeTags = strings(options, "excludeTags");
        if (!excludeTags.isEmpty()) {
            tests.add(entity -> excludeTags.stream().noneMatch(tag -> tagged(entity, tag)));
        }
    }

    /** An empty tag asks whether the entity carries any tag at all, the way a selector does. */
    private static boolean tagged(Entity entity, String tag) {
        Set<String> present = Platform.tagsOf(entity);
        return tag.isEmpty() ? !present.isEmpty() : present.contains(tag);
    }

    /** Options only a player can answer, so anything else is out once one of them is set. */
    private void players(JsonObject options) {
        String gameMode = Json.text(options, "gameMode", null);
        if (gameMode != null) tests.add(entity -> gameMode.equalsIgnoreCase(modeOf(entity)));

        Set<String> excludeGameModes = strings(options, "excludeGameModes");
        if (!excludeGameModes.isEmpty()) {
            tests.add(entity -> excludeGameModes.stream().noneMatch(mode -> mode.equalsIgnoreCase(modeOf(entity))));
        }

        Integer minLevel = integer(options, "minLevel");
        if (minLevel != null) tests.add(entity -> experience(entity) != null && experience(entity) >= minLevel);

        Integer maxLevel = integer(options, "maxLevel");
        if (maxLevel != null) tests.add(entity -> experience(entity) != null && experience(entity) <= maxLevel);
    }

    private static String modeOf(Entity entity) {
        return entity instanceof ServerPlayer player ? PlatformCommands.gameMode(player).getName() : null;
    }

    private static Integer experience(Entity entity) {
        return entity instanceof ServerPlayer player ? player.experienceLevel : null;
    }

    /** Where the entity is looking. Bedrock measures the horizontal one from -180 to 180. */
    private void rotations(JsonObject options) {
        Double minVertical = number(options, "minVerticalRotation");
        if (minVertical != null) tests.add(entity -> entity.getXRot() >= minVertical);

        Double maxVertical = number(options, "maxVerticalRotation");
        if (maxVertical != null) tests.add(entity -> entity.getXRot() <= maxVertical);

        Double minHorizontal = number(options, "minHorizontalRotation");
        if (minHorizontal != null) tests.add(entity -> Mth.wrapDegrees(entity.getYRot()) >= minHorizontal);

        Double maxHorizontal = number(options, "maxHorizontalRotation");
        if (maxHorizontal != null) tests.add(entity -> Mth.wrapDegrees(entity.getYRot()) <= maxHorizontal);
    }

    /** Distance from the query's own point, and the cuboid it may name instead. */
    private void place(JsonObject options) {
        if (location == null) return;
        Vec3 origin = new Vec3(location[0], location[1], location[2]);

        Double maxDistance = number(options, "maxDistance");
        if (maxDistance != null) tests.add(entity -> entity.position().distanceTo(origin) <= maxDistance);

        Double minDistance = number(options, "minDistance");
        if (minDistance != null) tests.add(entity -> entity.position().distanceTo(origin) >= minDistance);

        if (volume == null) return;
        AABB box = new AABB(origin.x, origin.y, origin.z,
            origin.x + volume[0], origin.y + volume[1], origin.z + volume[2]);
        tests.add(entity -> box.contains(entity.position()));
    }

    /** A scoreboard range. An entity with no score on the objective is outside every range. */
    private void scores(JsonObject options) {
        for (JsonObject option : objects(options, "scoreOptions")) {
            String objective = Json.text(option, "objective", null);
            if (objective == null) continue;

            Double minScore = number(option, "minScore");
            Double maxScore = number(option, "maxScore");
            boolean exclude = Json.bool(option, "exclude", false);
            tests.add(entity -> exclude != inRange(scores.apply(objective, entity.getScoreboardName()),
                minScore, maxScore));
        }
    }

    private static boolean inRange(Integer score, Double minimum, Double maximum) {
        return score != null && (minimum == null || score >= minimum)
            && (maximum == null || score <= maximum);
    }

    /** An entity property a pack declared, read straight from the store the script writes to. */
    private void properties(JsonObject options) {
        for (JsonObject option : objects(options, "propertyOptions")) {
            String property = Json.text(option, "propertyId", null);
            if (property == null) continue;

            JsonElement wanted = option.get("value");
            boolean exclude = Json.bool(option, "exclude", false);
            tests.add(entity -> exclude
                != compare(state.property(entity.getUUID(), property), wanted));
        }
    }

    /** Bedrock compares a property either against a bare value or through a named operator. */
    private static boolean compare(Object actual, JsonElement wanted) {
        if (wanted == null || wanted.isJsonNull()) return actual != null;
        if (wanted.isJsonPrimitive()) return equalTo(actual, wanted.getAsJsonPrimitive());

        JsonObject operator = wanted.getAsJsonObject();
        if (operator.has("equals")) return equalTo(actual, operator.getAsJsonPrimitive("equals"));
        if (operator.has("notEquals")) return !equalTo(actual, operator.getAsJsonPrimitive("notEquals"));
        if (!(actual instanceof Number number)) return false;

        double value = number.doubleValue();
        if (operator.has("greaterThan")) return value > operator.get("greaterThan").getAsDouble();
        if (operator.has("greaterThanOrEquals")) {
            return value >= operator.get("greaterThanOrEquals").getAsDouble();
        }
        if (operator.has("lessThan")) return value < operator.get("lessThan").getAsDouble();
        if (operator.has("lessThanOrEquals")) return value <= operator.get("lessThanOrEquals").getAsDouble();
        return operator.has("lowerBound") && operator.has("upperBound")
            && value >= operator.get("lowerBound").getAsDouble()
            && value <= operator.get("upperBound").getAsDouble();
    }

    private static boolean equalTo(Object actual, JsonPrimitive wanted) {
        if (actual == null) return false;
        if (wanted.isBoolean()) return Boolean.valueOf(wanted.getAsBoolean()).equals(actual);
        if (wanted.isNumber() && actual instanceof Number number) {
            return number.doubleValue() == wanted.getAsDouble();
        }
        return actual.toString().equals(wanted.getAsString());
    }

    /** `closest: n` and `farthest: n` keep the n nearest or furthest from the query's own point. */
    List<Entity> limit(List<Entity> found) {
        Integer count = closest != null ? closest : farthest;
        if (count == null || location == null || found.size() <= count) return found;

        Vec3 origin = new Vec3(location[0], location[1], location[2]);
        Comparator<Entity> byDistance = Comparator.comparingDouble(entity -> entity.position().distanceToSqr(origin));
        return found.stream()
            .sorted(closest != null ? byDistance : byDistance.reversed())
            .limit(count)
            .toList();
    }

    private static String typeId(Entity entity) {
        return AddonEntities.identifierOf(entity.getType());
    }

    private static String identifier(String type) {
        return AddonEntities.identifierOf(qualify(type));
    }

    private static String nameOf(Entity entity) {
        return entity.getCustomName() == null ? "" : entity.getCustomName().getString();
    }

    private static String qualify(String type) {
        return type.contains(":") ? type : "minecraft:" + type;
    }

    private static Double number(JsonObject options, String key) {
        return options.has(key) && options.get(key).isJsonPrimitive() ? options.get(key).getAsDouble() : null;
    }

    private static Integer integer(JsonObject options, String key) {
        return options.has(key) && options.get(key).isJsonPrimitive() ? options.get(key).getAsInt() : null;
    }

    private static List<JsonObject> objects(JsonObject options, String key) {
        if (!options.has(key) || !options.get(key).isJsonArray()) return List.of();
        return options.getAsJsonArray(key).asList().stream()
            .filter(JsonElement::isJsonObject)
            .map(JsonElement::getAsJsonObject)
            .toList();
    }

    private static Set<String> strings(JsonObject options, String key) {
        if (!options.has(key) || !options.get(key).isJsonArray()) return Set.of();
        Set<String> values = new java.util.LinkedHashSet<>();
        options.getAsJsonArray(key).forEach(element -> values.add(element.getAsString()));
        return values;
    }

    private static double[] point(JsonObject location) {
        return location == null ? null : new double[] {
            location.get("x").getAsDouble(), location.get("y").getAsDouble(), location.get("z").getAsDouble()};
    }
}
