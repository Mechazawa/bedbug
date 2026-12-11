package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.grading.ColourGrade;
import at.ioexception.mcaddon.bedrock.grading.GradeUniforms;
import at.ioexception.mcaddon.bedrock.grading.ToneMapper;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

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
 * partly by its neighbour. The blend here weighs the biomes on a six by six by six lattice of quarter
 * chunks around the camera with the same falling weights Java blends its fog colour with.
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

    /** Java's fog colour blend weights, read across a lattice point by how far the camera is past it. */
    private static final float[] KERNEL = {0, 1, 4, 6, 4, 1, 0};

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
        weigh(level, camera, (biome, weight) -> blend.add(grades.of(biome), weight));
        current = blend.result();
        return current;
    }

    /**
     * Hands every biome around the camera its weight in a blend, once per quarter chunk it fills on
     * the lattice.
     */
    static void weigh(ClientLevel level, Vec3 camera, BiConsumer<Holder<Biome>, Float> into) {
        double quartX = camera.x / 4 - 0.5;
        double quartY = camera.y / 4 - 0.5;
        double quartZ = camera.z / 4 - 0.5;
        int baseX = (int) Math.floor(quartX);
        int baseY = (int) Math.floor(quartY);
        int baseZ = (int) Math.floor(quartZ);
        for (int x = 0; x < 6; x++) {
            float weightX = weight(quartX - baseX, x);
            for (int y = 0; y < 6; y++) {
                float weightY = weightX * weight(quartY - baseY, y);
                for (int z = 0; z < 6; z++) {
                    float weight = weightY * weight(quartZ - baseZ, z);
                    if (weight <= 0) continue;
                    into.accept(biomeOf(level, baseX - 2 + x, baseY - 2 + y, baseZ - 2 + z), weight);
                }
            }
        }
    }

    /**
     * The biome of one cell four blocks a side. 26.4 keeps a biome per block rather than per cell, so
     * the block in the middle of the cell answers for it there.
     */
    static Holder<Biome> biomeOf(ClientLevel level,
        int quartX, int quartY, int quartZ) {
        //? if >=26.4 {
        /*return level.getBiome(quartX * 4 + 2, quartY * 4 + 2, quartZ * 4 + 2);
        *///?} else {
        return level.getNoiseBiome(quartX, quartY, quartZ);
        //?}
    }

    private static float weight(double past, int index) {
        return (float) (KERNEL[index + 1] + (KERNEL[index] - KERNEL[index + 1]) * past);
    }
}
