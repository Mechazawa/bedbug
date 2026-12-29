package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.bedrock.behaviour.ItemDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.RecipeDefinition;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.platform.PlatformLoot;
import at.ioexception.mcaddon.registry.AddonBrewing;
import at.ioexception.mcaddon.registry.RecipeRules;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Writes the Java recipes, their unlock advancements and the dyeing recipes of a converted add-on. */
public final class JavaRecipes {

    /** The station tags a converted recipe answers without needing a recipe type of its own. */
    private static final Set<String> PLAIN_STATIONS =
        Set.of("crafting_table", "smithing_table", "brewing_stand");

    /**
     * Crafting recipes, as a data pack the game reads out of the same directory.
     *
     * Bedrock's shaped recipes carry a pattern and a key map exactly as Java's do, so the conversion
     * is a rename. `tags` names the block the recipe is made at, and one Bedrock furnace recipe
     * listing four cookers becomes one Java recipe per cooker, because a Java cooking recipe names
     * the one block it belongs to.
     */
    public static void writeRecipes(PackOutput out, List<RecipeDefinition> recipes) throws IOException {
        JsonObject rules = new JsonObject();
        for (RecipeDefinition recipe : recipes) {
            switch (recipe.kind()) {
                case SHAPED -> writeRecipe(out, recipe, "", shaped(recipe), rules);
                case SHAPELESS -> writeRecipe(out, recipe, "",
                    recipe.tags().contains("stonecutter") ? stonecutting(recipe) : shapeless(recipe),
                    rules);
                case FURNACE -> {
                    for (Map.Entry<String, String> cooker : recipe.cookers().entrySet()) {
                        writeRecipe(out, recipe, cooker.getKey(), cooking(recipe, cooker.getValue()),
                            rules);
                    }
                }
                case SMITHING_TRANSFORM -> writeRecipe(out, recipe, "", smithingTransform(recipe),
                    rules);
                case SMITHING_TRIM -> {
                    for (Map.Entry<String, JsonObject> trim : smithingTrims(recipe).entrySet()) {
                        writeRecipe(out, recipe, trim.getKey(), trim.getValue(), rules);
                    }
                }
                default -> { }
            }
            reportStations(recipe);
        }
        if (!rules.isEmpty()) out.json(RecipeRules.FILE, rules);
    }

    private static void writeRecipe(PackOutput out, RecipeDefinition recipe, String suffix, JsonObject json,
        JsonObject rules) throws IOException {
        if (recipe.group() != null) json.addProperty("group", recipe.group());
        if (recipe.contexts().contains(RecipeDefinition.UnlockContext.ALWAYS_UNLOCKED)) {
            json.addProperty("show_notification", false);
        }

        Names.Identifier id = Names.split(recipe.identifier(), "minecraft");
        out.json(DataFolder.RECIPE, new Names.Identifier(id.namespace(), id.path() + suffix), json);

        RecipeRules.Rule rule = new RecipeRules.Rule(recipe.priority(), recipe.mirrors());
        if (!rule.equals(RecipeRules.Rule.DEFAULT)) rules.add(id.namespace() + ":" + id.path() + suffix, rule.json());

        if (recipe.unlock().isEmpty() && recipe.contexts().isEmpty()) return;
        out.json(DataFolder.ADVANCEMENT, new Names.Identifier(id.namespace(), "recipes/" + id.path() + suffix),
            unlockAdvancement(id.namespace() + ":" + id.path() + suffix, recipe.unlock(),
                recipe.contexts()));
    }

    /**
     * The brewing stand recipes. An item one names is the add-on's own or one the game already has,
     * because an id the registry has not got makes the game refuse the whole recipe.
     */
    public static void writeBrewing(PackOutput out, List<RecipeDefinition> recipes, List<ItemDefinition> items)
        throws IOException {
        Set<String> own = new HashSet<>();
        items.forEach(item -> own.add(BedrockItemNames.java(item.identifier())));
        for (AddonBrewing.Written written : AddonBrewing.recipes(recipes, name -> {
            String java = BedrockItemNames.java(name);
            Identifier id = java == null ? null : Identifier.tryParse(java);
            return id != null && (own.contains(java) || BuiltInRegistries.ITEM.containsKey(id)) ? java : null;
        })) {
            writeRecipe(out, written.recipe(), written.suffix(), written.json(), new JsonObject());
        }
    }

    /**
     * The advancement that hands a player a recipe, which is how Java says one is unlocked.
     *
     * Java keeps a recipe out of the book until an advancement rewards it, so a Bedrock `unlock`
     * list becomes one criterion per item named and holding any of them is enough. The recipe
     * itself is a criterion too, which is what gives the book entry to a player handed the recipe
     * by a command. Each context adds its own criterion. The advancement carries no display, so
     * nothing is shown when it is met. An `AlwaysUnlocked` recipe also asks for no unlock toast,
     * because it was never locked.
     */
    private static JsonObject unlockAdvancement(String recipe, List<String> unlock,
        Set<RecipeDefinition.UnlockContext> contexts) {
        JsonObject criteria = new JsonObject();
        JsonArray names = new JsonArray();

        JsonObject recipeConditions = new JsonObject();
        //? if >=26.3 {
        /*recipeConditions.addProperty("recipes", recipe);
        *///?} else {
        recipeConditions.addProperty("recipe", recipe);
        //?}
        criteria.add("has_the_recipe", trigger("minecraft:recipe_unlocked", recipeConditions));
        names.add("has_the_recipe");

        for (RecipeDefinition.UnlockContext context : contexts) {
            String name = context.name().toLowerCase(Locale.ROOT);
            criteria.add(name, context.criterion());
            names.add(name);
        }

        for (int i = 0; i < unlock.size(); i++) {
            JsonArray items = new JsonArray();
            items.add(PlatformLoot.heldItem(unlock.get(i)));
            JsonObject conditions = new JsonObject();
            conditions.add("items", items);

            criteria.add("has_item_" + i, trigger("minecraft:inventory_changed", conditions));
            names.add("has_item_" + i);
        }

        JsonArray requirements = new JsonArray();
        requirements.add(names);

        JsonArray rewarded = new JsonArray();
        rewarded.add(recipe);
        JsonObject rewards = new JsonObject();
        rewards.add("recipes", rewarded);

        JsonObject json = new JsonObject();
        json.addProperty("parent", "minecraft:recipes/root");
        json.add("criteria", criteria);
        json.add("requirements", requirements);
        json.add("rewards", rewards);
        return json;
    }

    private static JsonObject trigger(String name, JsonObject conditions) {
        JsonObject criterion = new JsonObject();
        criterion.addProperty("trigger", name);
        criterion.add("conditions", conditions);
        return criterion;
    }

    private static JsonObject shaped(RecipeDefinition recipe) {
        boolean bare = PlatformLoot.bareRecipeIngredients();
        JsonObject json = new JsonObject();
        json.addProperty("type", "minecraft:crafting_shaped");

        JsonArray pattern = new JsonArray();
        recipe.pattern().forEach(pattern::add);
        json.add("pattern", pattern);

        JsonObject key = new JsonObject();
        recipe.key().forEach((symbol, item) -> key.add(symbol, ingredient(item, bare)));
        json.add("key", key);
        return craftingResult(json, recipe);
    }

    private static JsonObject shapeless(RecipeDefinition recipe) {
        boolean bare = PlatformLoot.bareRecipeIngredients();
        JsonObject json = new JsonObject();
        json.addProperty("type", "minecraft:crafting_shapeless");

        JsonArray ingredients = new JsonArray();
        for (RecipeDefinition.Ingredient ingredient : recipe.ingredients()) {
            for (int i = 0; i < Math.max(1, ingredient.count()); i++) {
                ingredients.add(ingredient(ingredient.item(), bare));
            }
        }
        json.add("ingredients", ingredients);
        return craftingResult(json, recipe);
    }

    private static JsonObject cooking(RecipeDefinition recipe, String type) {
        JsonObject json = new JsonObject();
        json.addProperty("type", type);
        json.add("ingredient", ingredient(recipe.firstIngredient(), PlatformLoot.bareRecipeIngredients()));
        json.addProperty("experience", 0.1);
        json.addProperty("cookingtime", cookingTicks(type));
        PlatformLoot.simpleResult(json, recipe.result(), 1, recipe.resultComponents());
        return json;
    }

    /** Java's own time for each kind of cooking, which 26.3 no longer fills in when it is left out. */
    private static int cookingTicks(String type) {
        return switch (type) {
            case "minecraft:blasting", "minecraft:smoking" -> 100;
            case "minecraft:campfire_cooking" -> 600;
            default -> 200;
        };
    }

    private static JsonObject stonecutting(RecipeDefinition recipe) {
        JsonObject json = new JsonObject();
        json.addProperty("type", "minecraft:stonecutting");
        json.add("ingredient", ingredient(recipe.firstIngredient(), PlatformLoot.bareRecipeIngredients()));
        PlatformLoot.simpleResult(json, recipe.result(), Math.max(1, recipe.resultCount()),
            recipe.resultComponents());
        return json;
    }

    private static JsonObject smithingTransform(RecipeDefinition recipe) {
        boolean bare = PlatformLoot.bareRecipeIngredients();
        JsonObject json = new JsonObject();
        json.addProperty("type", "minecraft:smithing_transform");
        json.add("template", ingredient(recipe.smithing().template(), bare));
        json.add("base", ingredient(recipe.smithing().base(), bare));
        if (recipe.smithing().addition() != null) {
            json.add("addition", ingredient(recipe.smithing().addition(), bare));
        }
        return craftingResult(json, recipe);
    }

    /**
     * The Java recipes one smithing trim becomes, by the suffix each id takes.
     *
     * From 26 a Java trim recipe names its pattern. A Bedrock template item gives the pattern Java
     * ships under the same template, and `minecraft:trim_templates`, which Mojang's own trim recipe
     * names, gives every one of them, one recipe each. Bedrock reads a pattern off the template item
     * alone, so a template of a pack's own gives none and the recipe is reported.
     */
    private static Map<String, JsonObject> smithingTrims(RecipeDefinition recipe) {
        String template = recipe.smithing().template();
        if (!PlatformLoot.trimRecipeNamesPattern()) return Map.of("", smithingTrim(recipe, template, null));
        if (template.equals("#minecraft:" + TRIM_TEMPLATES)) {
            Map<String, JsonObject> each = new TreeMap<>();
            for (String pattern : PlatformLoot.trimPatterns()) {
                each.put("_" + pattern,
                    smithingTrim(recipe, "minecraft:" + pattern + TRIM_TEMPLATE_SUFFIX, pattern));
            }
            return each;
        }

        String pattern = template.startsWith("minecraft:") && template.endsWith(TRIM_TEMPLATE_SUFFIX)
            ? template.substring("minecraft:".length(), template.length() - TRIM_TEMPLATE_SUFFIX.length())
            : null;
        if (pattern == null || !PlatformLoot.trimPatterns().contains(pattern)) {
            GapReport.current().unsupported("recipe smithing trim pattern of " + template);
            return Map.of();
        }
        return Map.of("", smithingTrim(recipe, template, pattern));
    }

    private static final String TRIM_TEMPLATES = "trim_templates";
    private static final String TRIM_TEMPLATE_SUFFIX = "_armor_trim_smithing_template";

    private static JsonObject smithingTrim(RecipeDefinition recipe, String template, String pattern) {
        boolean bare = PlatformLoot.bareRecipeIngredients();
        JsonObject json = new JsonObject();
        json.addProperty("type", "minecraft:smithing_trim");
        json.add("template", ingredient(template, bare));
        json.add("base", ingredient(recipe.smithing().base(), bare));
        if (recipe.smithing().addition() != null) {
            json.add("addition", ingredient(recipe.smithing().addition(), bare));
        }
        if (pattern != null) json.addProperty("pattern", "minecraft:" + pattern);
        return json;
    }

    private static JsonObject craftingResult(JsonObject json, RecipeDefinition recipe) {
        JsonObject result = new JsonObject();
        result.addProperty(PlatformLoot.recipeResultKey(), recipe.result());
        result.addProperty("count", Math.max(1, recipe.resultCount()));
        if (recipe.resultComponents() != null) result.add("components", recipe.resultComponents());
        json.add("result", result);
        return json;
    }

    /** A station whose recipe type Java has none of is named rather than left doing nothing. */
    private static void reportStations(RecipeDefinition recipe) {
        recipe.tags().stream()
            .filter(tag -> !PLAIN_STATIONS.contains(tag) && !RecipeDefinition.COOKERS.containsKey(tag)
                && !"stonecutter".equals(tag))
            .forEach(tag -> GapReport.current().unsupported("recipe station " + tag));
    }

    /**
     * A dyeing recipe per dyeable item, for the versions that decide dyeing from one.
     *
     * Up to 1.21 membership of `#minecraft:dyeable` was the whole answer and there is no recipe to
     * write. The recipe holds no result of its own: the crafting grid keeps the item and changes
     * only the colour it carries.
     */
    public static void writeDyeRecipes(PackOutput out, List<ItemDefinition> items) throws IOException {
        if (!PlatformLoot.dyeingIsARecipe()) return;

        for (ItemDefinition item : items) {
            if (item.dyeColour() < 0) continue;

            Names.Identifier id = Names.split(item.identifier(), "minecraft");
            String name = id.namespace() + ":" + id.path();

            JsonObject json = new JsonObject();
            json.addProperty("type", "minecraft:crafting_dye");
            json.addProperty("dye", "#minecraft:dyes");
            json.addProperty("target", name);
            JsonObject result = new JsonObject();
            result.addProperty(PlatformLoot.recipeResultKey(), name);
            json.add("result", result);

            out.json(DataFolder.RECIPE, new Names.Identifier(id.namespace(), id.path() + "_dyed"), json);
        }
    }


    /**
     * One ingredient, as the running version writes one.
     *
     * A name opening with `#` is a tag, which the object form states under its own key and the bare
     * form states with the marker left where it is. Components after the id make the ingredient
     * match only a stack carrying them, which Fabric's components ingredient does.
     */
    private static JsonElement ingredient(String named, boolean bare) {
        JsonObject components = RecipeDefinition.ingredientComponents(named);
        String item = RecipeDefinition.itemId(named);
        if (components != null) {
            JsonObject matching = new JsonObject();
            matching.addProperty("fabric:type", "fabric:components");
            matching.add("base", ingredient(item, bare));
            matching.add("components", components);
            return matching;
        }
        if (bare) return new com.google.gson.JsonPrimitive(item);
        JsonObject wrapped = new JsonObject();
        wrapped.addProperty(item.startsWith("#") ? "tag" : "item",
            item.startsWith("#") ? item.substring(1) : item);
        return wrapped;
    }

    private JavaRecipes() {
    }
}
