package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.mixin.ShapedRecipeAccessor;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the active add-ons' recipes say beyond what Java's recipe file holds.
 *
 * `priority` decides between recipes matching one grid: Bedrock crafts the recipe with the lowest
 * number, and a recipe that states none has 0. Java takes the first match in load order, so the
 * matches are put in priority order and the sort keeps load order between equal numbers.
 *
 * `assume_symmetry` false keeps a shaped recipe from matching its mirror image, which Java always
 * tries. The patterns of such recipes are collected as the server loads its recipes.
 */
public final class RecipeRules {
    /** Written beside a converted add-on's `data/`: each recipe stating a rule, by id. */
    public static final String FILE = "mcaddon_recipe_rules.json";

    /** A recipe's rules, as Bedrock's defaults have them where the recipe states none. */
    public record Rule(int priority, boolean mirrors) {
        public static final Rule DEFAULT = new Rule(0, true);

        public JsonObject json() {
            JsonObject json = new JsonObject();
            if (priority != 0) json.addProperty("priority", priority);
            if (!mirrors) json.addProperty("mirrors", false);
            return json;
        }

        static Rule read(JsonObject json) {
            return new Rule((int) Json.numberWithoutReport(json, "priority", 0), Json.bool(json, "mirrors", true));
        }
    }

    private static AddonSet readFrom;
    private static Map<String, Rule> read = Map.of();
    private static volatile Set<ShapedRecipePattern> unmirrored = Set.of();

    private RecipeRules() {
    }

    public static <T extends net.minecraft.world.item.crafting.Recipe<?>> Stream<RecipeHolder<T>> sorted(
        Stream<RecipeHolder<T>> matches) {
        Map<String, Rule> rules = ofActive();
        if (rules.isEmpty()) return matches;

        return matches.sorted(Comparator.comparingInt(
            holder -> rules.getOrDefault(Platform.idOf(holder.id()).toString(), Rule.DEFAULT).priority()));
    }

    public static boolean mirrors(ShapedRecipePattern pattern) {
        return !unmirrored.contains(pattern);
    }

    /** Collects the patterns of the recipes stating `assume_symmetry` false, once the server's recipes load. */
    public static void collect(MinecraftServer server) {
        Set<ShapedRecipePattern> found = Collections.newSetFromMap(new IdentityHashMap<>());
        ofActive().entrySet().stream()
            .filter(entry -> !entry.getValue().mirrors())
            .map(entry -> server.getRecipeManager()
                .byKey(ResourceKey.create(Registries.RECIPE, net.minecraft.resources.Identifier.parse(entry.getKey()))))
            .flatMap(java.util.Optional::stream)
            .filter(holder -> holder.value() instanceof ShapedRecipe)
            .map(holder -> ((ShapedRecipeAccessor) holder.value()).mcaddon$pattern())
            .forEach(found::add);
        unmirrored = found;
    }

    private static synchronized Map<String, Rule> ofActive() {
        AddonSet active = ActiveAddons.active();
        if (active != readFrom) {
            Map<String, Rule> rules = new HashMap<>();
            for (ConvertedPack pack : active.converted()) {
                Path file = pack.root().resolve(FILE);
                if (!Files.isRegularFile(file)) continue;

                try {
                    rules.putAll(Json.parseObject(file).entrySet().stream().collect(Collectors.toMap(
                        Map.Entry::getKey, entry -> Rule.read(entry.getValue().getAsJsonObject()))));
                } catch (IOException | RuntimeException unreadable) {
                    McAddon.LOGGER.warn("Could not read {}: {}", file, unreadable.toString());
                }
            }
            read = Map.copyOf(rules);
            readFrom = active;
        }
        return read;
    }
}
