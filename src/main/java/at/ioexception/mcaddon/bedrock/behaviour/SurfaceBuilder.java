package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.convert.BedrockBlockNames;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.core.HolderGetter;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.VerticalAnchor;
import net.minecraft.world.level.levelgen.placement.CaveSurface;
//? if >=26.3 {
/*import net.minecraft.world.level.levelgen.material.condition.MaterialCondition;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;

import static net.minecraft.world.level.levelgen.material.MaterialRules.abovePreliminarySurface;
import static net.minecraft.world.level.levelgen.material.MaterialRules.bandlands;
import static net.minecraft.world.level.levelgen.material.MaterialRules.hole;
import static net.minecraft.world.level.levelgen.material.MaterialRules.ifTrue;
import static net.minecraft.world.level.levelgen.material.MaterialRules.isBiome;
import static net.minecraft.world.level.levelgen.material.MaterialRules.noiseCondition2d;
import static net.minecraft.world.level.levelgen.material.MaterialRules.not;
import static net.minecraft.world.level.levelgen.material.MaterialRules.sequence;
import static net.minecraft.world.level.levelgen.material.MaterialRules.state;
import static net.minecraft.world.level.levelgen.material.MaterialRules.stoneDepthCheck;
import static net.minecraft.world.level.levelgen.material.MaterialRules.waterBlockCheck;
import static net.minecraft.world.level.levelgen.material.MaterialRules.waterStartCheck;
import static net.minecraft.world.level.levelgen.material.MaterialRules.yBlockCheck;
import static net.minecraft.world.level.levelgen.material.MaterialRules.yStartCheck;
*///?} else {
import net.minecraft.world.level.levelgen.SurfaceRules.ConditionSource;
import net.minecraft.world.level.levelgen.SurfaceRules.RuleSource;

import static net.minecraft.world.level.levelgen.SurfaceRules.abovePreliminarySurface;
import static net.minecraft.world.level.levelgen.SurfaceRules.bandlands;
import static net.minecraft.world.level.levelgen.SurfaceRules.hole;
import static net.minecraft.world.level.levelgen.SurfaceRules.ifTrue;
import static net.minecraft.world.level.levelgen.SurfaceRules.isBiome;
//? if >=26.2 {
import static net.minecraft.world.level.levelgen.SurfaceRules.noiseCondition2d;
//?} else {
/*import static net.minecraft.world.level.levelgen.SurfaceRules.noiseCondition;
*///?}
import static net.minecraft.world.level.levelgen.SurfaceRules.not;
import static net.minecraft.world.level.levelgen.SurfaceRules.sequence;
import static net.minecraft.world.level.levelgen.SurfaceRules.state;
import static net.minecraft.world.level.levelgen.SurfaceRules.stoneDepthCheck;
import static net.minecraft.world.level.levelgen.SurfaceRules.waterBlockCheck;
import static net.minecraft.world.level.levelgen.SurfaceRules.waterStartCheck;
import static net.minecraft.world.level.levelgen.SurfaceRules.yBlockCheck;
import static net.minecraft.world.level.levelgen.SurfaceRules.yStartCheck;
//?}

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The materials a biome's surface is built from, as `minecraft:surface_builder` states them, or the
 * older `minecraft:surface_parameters` and `minecraft:*_surface` components.
 *
 * Java builds every surface of a dimension from one surface rule. A pack biome's builder becomes a
 * rule asking for that biome, laid ahead of the dimension's own, so the columns a replacement takes
 * are painted with the pack's materials and every other column is left to Java.
 */
public record SurfaceBuilder(String type, JsonObject body) {
    /** The components naming a builder in the form packs wrote before `minecraft:surface_builder`. */
    private static final Map<String, String> LEGACY = Map.of(
        "minecraft:surface_parameters", "overworld",
        "minecraft:frozen_ocean_surface", "frozen_ocean",
        "minecraft:mesa_surface", "mesa",
        "minecraft:swamp_surface", "swamp",
        "minecraft:capped_surface", "capped",
        "minecraft:the_end_surface", "the_end",
        "minecraft:noise_gradient_surface", "noise_gradient");

    /** The builder fields no rule here reads, by the builder that states them. */
    private static final Map<String, List<String>> UNREAD = Map.of(
        "frozen_ocean", List.of("icebergs"),
        "noise_gradient", List.of("noise_gradient"));

    /** The stone layers Java's own rules lay bedrock in, at the floor and under a roof. */
    private static final int BEDROCK_LAYERS = 5;

    /** Java's wooded badlands lays its coarse dirt and grass from this height. */
    private static final int WOODED_BADLANDS_TOP = 97;
    private static final int BADLANDS_MIDDLE = 74;

    /** The biome's builder, or null when it states none. */
    public static SurfaceBuilder tryFrom(Map<String, JsonObject> components) {
        JsonObject current = components.get("minecraft:surface_builder");
        if (current != null && current.has("builder") && current.get("builder").isJsonObject()) {
            JsonObject builder = current.getAsJsonObject("builder");
            String type = Json.text(builder, "type", "minecraft:overworld");
            return new SurfaceBuilder(type.substring(type.indexOf(':') + 1), builder);
        }
        return LEGACY.entrySet().stream().filter(entry -> components.containsKey(entry.getKey()))
            .map(entry -> new SurfaceBuilder(entry.getValue(), components.get(entry.getKey())))
            .findFirst().orElse(null);
    }

    public static boolean names(String component) {
        return component.equals("minecraft:surface_builder") || LEGACY.containsKey(component);
    }

    /** Names what of this builder no Java rule carries. */
    public void report() {
        UNREAD.getOrDefault(type, List.of())
            .forEach(part -> GapReport.current().unsupported("biome surface builder " + type + " " + part));
        if (type.equals("mesa") && Json.bool(body, "bryce_pillars", false)) {
            GapReport.current().unsupported("biome surface builder mesa bryce_pillars");
        }
        JsonElement sea = body.get("sea_material");
        String fluid = sea == null ? null : material(sea);
        if (fluid != null && !fluid.equals("minecraft:water") && !fluid.equals("minecraft:lava")) {
            GapReport.current().unsupported("biome surface builder sea_material " + fluid);
        }
    }

    /**
     * The rule painting this biome's columns, or null for a builder no rule is made of.
     *
     * Every layer stays inside the bedrock layers Java's own rule lays, because Bedrock places its
     * bedrock whatever the builder says. The foundation replaces the dimension's default block only
     * where it names another block, so Java's deepslate and ore veins stay where it names that one.
     */
    //? if >=26.3 {
    /*public MaterialRule rule(HolderGetter<Biome> biomes, ResourceKey<Biome> biome, int seaLevel,
        BlockState defaultBlock) {
        List<MaterialRule> layers = new ArrayList<>();
    *///?} else {
    public RuleSource rule(HolderGetter<Biome> biomes, ResourceKey<Biome> biome, int seaLevel,
        BlockState defaultBlock) {
        List<RuleSource> layers = new ArrayList<>();
    //?}
        switch (type) {
            case "overworld", "frozen_ocean", "swamp" ->
                layers.add(ifTrue(abovePreliminarySurface(), overworld(seaLevel, type.equals("swamp"))));
            case "mesa" -> layers.add(ifTrue(abovePreliminarySurface(), mesa(seaLevel)));
            case "capped" -> layers.addAll(capped(seaLevel));
            case "the_end" -> layers.add(ifTrue(abovePreliminarySurface(), state(defaultBlock)));
            default -> {
                return null;
            }
        }
        BlockState foundation = block("foundation_material");
        if (foundation != null && foundation != defaultBlock) layers.add(state(foundation));
        if (layers.isEmpty()) return null;

        //? if >=26.3 {
        /*MaterialCondition inBiome = isBiome(biomes, biome);
        *///?} else if >=26.2 {
        ConditionSource inBiome = isBiome(biomes, biome);
        //?} else {
        /*ConditionSource inBiome = isBiome(biome);
        *///?}
        return ifTrue(inBiome, ifTrue(yBlockCheck(VerticalAnchor.aboveBottom(BEDROCK_LAYERS), 0),
            ifTrue(not(yBlockCheck(VerticalAnchor.belowTop(BEDROCK_LAYERS), 0)), layered(layers))));
    }

    /**
     * Bedrock's overworld floor, which is the layering Java built before 1.18: the top material where
     * the floor is dry or within a block of the sea's surface, the mid material on a floor under water
     * down to `sea_floor_depth` below sea level, and the sea floor material on a floor deeper than that.
     * The mid material goes on under a floor as far as Java's own surface depth reaches, above that
     * same line.
     *
     * A swamp first lays its puddles: water on a floor from `max_puddle_depth_below_sea_level` below
     * sea level up to the sea, where Java's swamp noise is above nothing. Mojang's swamp states 1 and
     * its mangrove swamp 3, which are the two heights Java's own swamp rules lay their puddles from.
     */
    //? if >=26.3 {
    /*private MaterialRule overworld(int seaLevel, boolean puddles) {
        List<MaterialRule> floor = new ArrayList<>();
    *///?} else {
    private RuleSource overworld(int seaLevel, boolean puddles) {
        List<RuleSource> floor = new ArrayList<>();
    //?}
        var shallow = yBlockCheck(VerticalAnchor.absolute(seaLevel - (int) Json.number(body, "sea_floor_depth", 7)), 0);
        BlockState top = block("top_material");
        BlockState mid = block("mid_material");
        BlockState seaFloor = block("sea_floor_material");
        if (puddles) {
            int depth = (int) Json.number(body, "max_puddle_depth_below_sea_level", 0);
            //? if >=26.2 {
            var wet = noiseCondition2d(Noises.SWAMP, 0.0);
            //?} else {
            /*var wet = noiseCondition(Noises.SWAMP, 0.0);
            *///?}
            floor.add(ifTrue(yBlockCheck(VerticalAnchor.absolute(seaLevel - depth), 0),
                ifTrue(not(yBlockCheck(VerticalAnchor.absolute(seaLevel), 0)),
                    ifTrue(wet, state(Blocks.WATER.defaultBlockState())))));
        }
        if (top != null) {
            floor.add(ifTrue(waterBlockCheck(-1, 0), state(top)));
            floor.add(ifTrue(yBlockCheck(VerticalAnchor.absolute(seaLevel - 1), 0), state(top)));
        }
        if (mid != null) floor.add(ifTrue(shallow, state(mid)));
        if (seaFloor != null) floor.add(state(seaFloor));

        var onFloor = floor.isEmpty() ? null : ifTrue(stoneDepthCheck(0, false, CaveSurface.FLOOR), layered(floor));
        var underFloor = mid == null ? null
            : ifTrue(stoneDepthCheck(0, true, CaveSurface.FLOOR), ifTrue(shallow, state(mid)));
        if (onFloor == null) return underFloor;
        return underFloor == null ? onFloor : layered(List.of(onFloor, underFloor));
    }

    /**
     * Java's badlands with the pack's materials where Java's rule names the same layer: the top
     * material on a dry floor, the hard clay in the bands and the clay over the floor of shallow
     * water. The coloured strata are Java's own, which carry Bedrock's colours. `has_forest` lays
     * Java's wooded badlands coarse dirt and grass on the plateau tops.
     */
    //? if >=26.3 {
    /*private MaterialRule mesa(int seaLevel) {
        List<MaterialRule> floor = new ArrayList<>();
        List<MaterialRule> bands = new ArrayList<>();
        List<MaterialRule> column = new ArrayList<>();
    *///?} else {
    private RuleSource mesa(int seaLevel) {
        List<RuleSource> floor = new ArrayList<>();
        List<RuleSource> bands = new ArrayList<>();
        List<RuleSource> column = new ArrayList<>();
    //?}
        BlockState top = block("top_material");
        BlockState hardClay = block("hard_clay_material");
        BlockState clay = block("clay_material");
        BlockState seaFloor = block("sea_floor_material");
        var orange = state(resolve(new JsonPrimitive("minecraft:orange_terracotta")));
        var middle = yStartCheck(VerticalAnchor.absolute(BADLANDS_MIDDLE), 1);
        var notUnderDeepWater = waterStartCheck(-6, -1);
        //? if >=26.2 {
        var clayBands = List.of(noiseCondition2d(Noises.SURFACE, -0.909, -0.5454),
            noiseCondition2d(Noises.SURFACE, -0.1818, 0.1818), noiseCondition2d(Noises.SURFACE, 0.5454, 0.909));
        //?} else {
        /*var clayBands = List.of(noiseCondition(Noises.SURFACE, -0.909, -0.5454),
            noiseCondition(Noises.SURFACE, -0.1818, 0.1818), noiseCondition(Noises.SURFACE, 0.5454, 0.909));
        *///?}

        if (Json.bool(body, "has_forest", false)) {
            var coarse = state(Blocks.COARSE_DIRT.defaultBlockState());
            floor.add(ifTrue(yBlockCheck(VerticalAnchor.absolute(WOODED_BADLANDS_TOP), 2), sequence(
                ifTrue(clayBands.get(0), coarse), ifTrue(clayBands.get(1), coarse), ifTrue(clayBands.get(2), coarse),
                ifTrue(waterBlockCheck(0, 0), state(Blocks.GRASS_BLOCK.defaultBlockState())),
                state(Blocks.DIRT.defaultBlockState()))));
        }
        if (hardClay != null) clayBands.forEach(band -> bands.add(ifTrue(band, state(hardClay))));
        bands.add(bandlands());
        floor.add(ifTrue(middle, layered(bands)));
        if (top != null) floor.add(ifTrue(waterBlockCheck(-1, 0), state(top)));
        floor.add(ifTrue(not(hole()), orange));
        if (clay != null) floor.add(ifTrue(notUnderDeepWater, state(clay)));
        if (seaFloor != null) floor.add(state(seaFloor));

        column.add(ifTrue(stoneDepthCheck(0, false, CaveSurface.FLOOR), layered(floor)));
        column.add(ifTrue(yStartCheck(VerticalAnchor.absolute(seaLevel), -1), sequence(
            ifTrue(yBlockCheck(VerticalAnchor.absolute(seaLevel), 0), ifTrue(not(middle), orange)), bandlands())));
        if (clay != null) {
            column.add(ifTrue(stoneDepthCheck(0, true, CaveSurface.FLOOR), ifTrue(notUnderDeepWater, state(clay))));
        }
        return layered(column);
    }

    /**
     * Floors and ceilings anywhere in the column, each list laid from the open side inwards one block
     * a material. The beach material takes the floor within two blocks of the sea's surface, the band
     * Java's nether lays its gravel and soul sand in around its lava sea.
     */
    //? if >=26.3 {
    /*private List<MaterialRule> capped(int seaLevel) {
        List<MaterialRule> layers = new ArrayList<>();
    *///?} else {
    private List<RuleSource> capped(int seaLevel) {
        List<RuleSource> layers = new ArrayList<>();
    //?}
        BlockState beach = block("beach_material");
        if (beach != null) {
            layers.add(ifTrue(stoneDepthCheck(0, false, CaveSurface.FLOOR),
                ifTrue(yBlockCheck(VerticalAnchor.absolute(seaLevel - 2), 0),
                    ifTrue(not(yBlockCheck(VerticalAnchor.absolute(seaLevel + 2), 0)), state(beach)))));
        }
        List<BlockState> floors = blocks("floor_materials");
        for (int depth = 0; depth < floors.size(); depth++) {
            layers.add(ifTrue(stoneDepthCheck(depth, false, CaveSurface.FLOOR), state(floors.get(depth))));
        }
        List<BlockState> ceilings = blocks("ceiling_materials");
        for (int depth = 0; depth < ceilings.size(); depth++) {
            layers.add(ifTrue(stoneDepthCheck(depth, false, CaveSurface.CEILING), state(ceilings.get(depth))));
        }
        return layers;
    }

    /** The rules tried in order, which the version's own sequence takes as an array or a list. */
    //? if >=26.3 {
    /*private static MaterialRule layered(List<MaterialRule> rules) {
        return sequence(rules);
    }
    *///?} else {
    private static RuleSource layered(List<RuleSource> rules) {
        return sequence(rules.toArray(RuleSource[]::new));
    }
    //?}

    private BlockState block(String field) {
        JsonElement declared = body.get(field);
        return declared == null ? null : resolve(declared);
    }

    private List<BlockState> blocks(String field) {
        return Json.list(body, field).stream().map(SurfaceBuilder::resolve)
            .filter(Objects::nonNull).toList();
    }

    private static String material(JsonElement declared) {
        return declared.isJsonPrimitive() ? declared.getAsString()
            : declared.isJsonObject() ? Json.text(declared.getAsJsonObject(), "name", null) : null;
    }

    /** The block a Bedrock block specifier names, a name or a name with its states, or null. */
    private static BlockState resolve(JsonElement declared) {
        String name = material(declared);
        if (name == null) return null;

        JsonObject states = declared.isJsonObject() ? declared.getAsJsonObject().getAsJsonObject("states") : null;
        Map<String, Object> stated = new LinkedHashMap<>();
        if (states != null) {
            states.entrySet().forEach(entry -> stated.put(entry.getKey(), entry.getValue().getAsString()));
        }
        BedrockBlockNames.Resolved found = BedrockBlockNames.state(name, stated);
        if (found == null) {
            GapReport.current().unsupported("biome surface block " + name);
            return null;
        }
        found.unread().forEach(detail -> GapReport.current().unsupported("biome surface " + detail));
        return found.state();
    }
}
