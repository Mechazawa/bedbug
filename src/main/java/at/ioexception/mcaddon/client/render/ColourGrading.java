package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.grading.AutoExposure;
import at.ioexception.mcaddon.bedrock.grading.ColourGrade;
import at.ioexception.mcaddon.bedrock.grading.EngineValues;
import at.ioexception.mcaddon.bedrock.grading.GradeUniforms;
import at.ioexception.mcaddon.bedrock.grading.ToneMapper;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;

import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which grade each biome takes, and the grade the frame is drawn with where the camera stands.
 *
 * A biome takes the collection its client biome names through `minecraft:color_grading_identifier`.
 * Bedrock's own client biomes name one each, so a pack shipping a collection under one of those
 * identifiers grades the game's biomes that name it; {@link #VANILLA} is that naming, read from
 * Mojang's resource pack and carried onto Java's spelling of each biome. A biome named by neither takes
 * the collection in a pack's `color_grading/color_grading.json`. An identifier no installed pack
 * defines is one of Bedrock's own collections, which grades as Mojang's file says where Bedrock's
 * default visuals are held (`MojangDownload.VISUALS`), and else grades nothing.
 *
 * Bedrock blends the grade by where the camera is, so a frame near the edge of a biome is graded
 * partly by its neighbour: the grades of the biomes at the corners of the cell holding the camera
 * ({@link BiomeCorners}), every field summed by weight and the temperature in kelvin.
 *
 * A frame Bedbug Vibrant lights with Bedrock's light is always exposed and tone mapped, as Bedrock
 * exposes every frame under Vibrant Visuals: a block lit room is measured for that exposure and is
 * near black without it. With the Colour Grading option off, or no grade shipped, that frame takes
 * {@link #EXPOSED}, and a pack's grade naming no operator takes `generic`.
 */
public final class ColourGrading {
    /** Bedrock's naming of its own biomes' grades, by the Java biome each one is. */
    static final Map<String, List<String>> VANILLA = Map.ofEntries(
        Map.entry("minecraft:cold_color_grading", List.of("deep_frozen_ocean", "frozen_ocean",
            "frozen_peaks", "frozen_river", "snowy_beach", "snowy_plains", "snowy_taiga")),
        Map.entry("minecraft:coolish_color_grading", List.of("cold_ocean", "deep_cold_ocean", "grove",
            "jagged_peaks", "old_growth_pine_taiga", "old_growth_spruce_taiga", "pale_garden",
            "snowy_slopes", "taiga", "windswept_forest", "windswept_gravelly_hills", "windswept_hills")),
        Map.entry("minecraft:default_color_grading", List.of("basalt_deltas", "beach", "birch_forest",
            "cherry_grove", "crimson_forest", "deep_dark", "deep_ocean", "dripstone_caves",
            "end_barrens", "end_highlands", "end_midlands", "flower_forest", "forest", "meadow",
            "nether_wastes", "ocean", "old_growth_birch_forest", "plains", "river", "small_end_islands",
            "soul_sand_valley", "stony_shore", "sunflower_plains", "the_end", "warped_forest")),
        Map.entry("minecraft:desert_color_grading", List.of("desert")),
        Map.entry("minecraft:ice_plains_spikes_color_grading", List.of("ice_spikes")),
        Map.entry("minecraft:mangrove_swamp_color_grading", List.of("mangrove_swamp")),
        Map.entry("minecraft:mesa_color_grading", List.of("badlands", "eroded_badlands", "wooded_badlands")),
        Map.entry("minecraft:mushroom_island_color_grading", List.of("mushroom_fields")),
        Map.entry("minecraft:roofed_forest_color_grading", List.of("dark_forest")),
        Map.entry("minecraft:swampland_color_grading", List.of("swamp")),
        Map.entry("minecraft:warmish_color_grading", List.of("bamboo_jungle", "deep_lukewarm_ocean",
            "jungle", "lukewarm_ocean", "lush_caves", "savanna", "savanna_plateau", "sparse_jungle",
            "stony_peaks", "sulfur_caves", "warm_ocean", "windswept_savanna")));

    private static GradeUniforms current = GradeUniforms.NONE;

    /** No grade, `generic` and Bedrock's auto exposure. */
    static final GradeUniforms EXPOSED = ColourGrade.NONE.uniforms(ToneMapper.GENERIC.bedrockName());

    /** The grade each biome takes, read from a set of packs. */
    public static final class Grades {
        private final Map<String, GradeUniforms> byBiome;
        /** The same, looked up once per biome a frame samples rather than once per sample. */
        private final Map<Holder<Biome>, GradeUniforms> byHolder = new IdentityHashMap<>();
        private final GradeUniforms unnamed;
        private final boolean graded;
        /**
         * The grades a frame lit with Bedrock's light takes: a grade naming no operator maps with
         * `generic`, and a biome with no grade takes {@link #EXPOSED}.
         */
        private final Grades exposed;

        private Grades(Map<String, GradeUniforms> byBiome, GradeUniforms unnamed, boolean graded,
            Grades exposed) {
            this.byBiome = byBiome;
            this.unnamed = unnamed;
            this.graded = graded;
            this.exposed = exposed == null ? this : exposed;
        }

        static Grades read(List<ConvertedPack> packs) {
            Map<String, ColourGrade> grades = new HashMap<>();
            Map<String, String> named = new HashMap<>();
            VANILLA.forEach((grade, biomes) -> biomes.forEach(biome -> named.put("minecraft:" + biome, grade)));
            String wholeWorld = null;

            for (ConvertedPack converted : packs) {
                grades.putAll(ColourGrade.readAll(converted.pack()));
                String packWide = ColourGrade.wholeWorld(converted.pack());
                if (packWide != null) wholeWorld = packWide;
                named.putAll(ClientBiomeDefinition.collectionsNamed(converted.pack(), converted.namespace(),
                    "color_grading_identifier"));
            }

            ColourGrade wholeWorldGrade = wholeWorld == null ? null : grades.get(wholeWorld);
            String wholeWorldOperator = wholeWorldGrade == null ? null : wholeWorldGrade.toneMapping();
            Grades exposed = build(grades, named, wholeWorld,
                wholeWorldOperator == null ? ToneMapper.GENERIC.bedrockName() : wholeWorldOperator, EXPOSED, null);
            return build(grades, named, wholeWorld, wholeWorldOperator, GradeUniforms.NONE, exposed);
        }

        private static Grades build(Map<String, ColourGrade> grades, Map<String, String> named, String wholeWorld,
            String wholeWorldOperator, GradeUniforms ungraded, Grades exposed) {
            Map<String, GradeUniforms> uniforms = new HashMap<>();
            grades.forEach((identifier, grade) -> uniforms.put(identifier, grade.uniforms(wholeWorldOperator)));
            Map<String, GradeUniforms> byBiome = new HashMap<>();
            named.forEach((biome, grade) -> byBiome.put(biome, uniforms.getOrDefault(grade, ungraded)));
            return new Grades(byBiome, wholeWorld == null ? ungraded : uniforms.getOrDefault(wholeWorld, ungraded),
                !grades.isEmpty(), exposed);
        }

        /** The grade one biome takes on its own. */
        public GradeUniforms of(Holder<Biome> biome) {
            return byHolder.computeIfAbsent(biome, holder -> holder.unwrapKey()
                .map(key -> byBiome.getOrDefault(Platform.idOf(key).toString(), unnamed))
                .orElse(unnamed));
        }
    }

    private ColourGrading() {
    }

    /** The grade the last frame was drawn with. */
    public static GradeUniforms current() {
        return current;
    }

    /** Works out the grade for a frame seen from this point. */
    public static GradeUniforms at(ClientLevel level, Vec3 camera) {
        Grades read = VibrantSettings.active().grades();
        boolean lit = VibrantPack.drawsBedrockLight();
        if (!read.graded || !VibrantVisuals.COLOUR_GRADING.on()) {
            current = lit ? EXPOSED : GradeUniforms.NONE;
            return current;
        }
        Grades grades = lit ? read.exposed : read;

        GradeUniforms.Blend blend = new GradeUniforms.Blend();
        BiomeCorners.around(level, camera).corners()
            .forEach(corner -> blend.add(grades.of(corner.biome()), corner.weight()));
        current = blend.result();
        return current;
    }

    /** The biome stored at a block: its four block cell's, or from 26.4 the block's own. */
    static Holder<Biome> biomeAt(ClientLevel level, BlockPos block) {
        //? if >=26.4 {
        /*return level.getBiome(block.getX(), block.getY(), block.getZ());
        *///?} else {
        return level.getNoiseBiome(block.getX() >> 2, block.getY() >> 2, block.getZ() >> 2);
        //?}
    }


    /** Whether the grade reads the frame as a scene, and `generic`'s numbers the pack hands it on through. */
    static void writeState(FloatBuffer state, StateRows.Tick tick) {
        StateSlot.GRADE_READS_SCENE.put(state, current().toneMaps() ? 1 : 0);
        StateSlot.GENERIC_CURVE.put(state, EngineValues.GENERIC_CONTRAST, EngineValues.GENERIC_SCALE,
            EngineValues.GENERIC_OFFSET, EngineValues.GENERIC_CROSSTALK);
        StateSlot.GENERIC_CROSS_SATURATION.put(state, EngineValues.GENERIC_CROSS_SATURATION);
        StateSlot.REFERENCE_EXPOSURE.put(state, AutoExposure.REFERENCE);
    }
}
