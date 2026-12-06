package at.ioexception.mcaddon.worldgen;

import at.ioexception.mcaddon.McAddon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;

/**
 * The feature types and the placement modifier this mod adds for the Bedrock features Java has no
 * type for.
 *
 * Each feature is a record of its own fields that places itself. From 26.3 that record is a Java
 * feature; before it, it is the configuration of `Placing`, the one feature type that hands its
 * placement to its configuration.
 */
public final class BedrockFeatures {
    public static final String SCATTER = McAddon.MOD_ID + ":scatter";
    public static final String AGGREGATE = McAddon.MOD_ID + ":aggregate";
    public static final String SINGLE_BLOCK = McAddon.MOD_ID + ":single_block";
    public static final String GROWING_PLANT = McAddon.MOD_ID + ":growing_plant";
    public static final String MULTIFACE = McAddon.MOD_ID + ":multiface";
    public static final String MULTIPART_BLOCK_COLUMN = McAddon.MOD_ID + ":multipart_block_column";
    public static final String PARTIALLY_EXPOSED_BLOB = McAddon.MOD_ID + ":partially_exposed_blob";
    public static final String CONDITIONAL_LIST = McAddon.MOD_ID + ":conditional_list";
    public static final String SEARCH = McAddon.MOD_ID + ":search";
    public static final String SCAN_SURFACE = McAddon.MOD_ID + ":scan_surface";
    public static final String FOSSIL = McAddon.MOD_ID + ":fossil";
    public static final String TREE = McAddon.MOD_ID + ":tree";
    public static final String STRUCTURE_TEMPLATE = McAddon.MOD_ID + ":structure_template";
    public static final String DECORATION = McAddon.MOD_ID + ":decoration";
    public static final String BASE_CLUSTER = McAddon.MOD_ID + ":base_cluster";
    public static final String LEANING_TRUNK = McAddon.MOD_ID + ":leaning_trunk_placer";
    public static final String CAVE_CARVER = McAddon.MOD_ID + ":cave_carver";
    public static final String HEIGHT_DIFFERENCE = McAddon.MOD_ID + ":height_difference";

    private BedrockFeatures() {
    }

    public static void register() {
        //? if >=26.3 {
        /*Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("scatter"), ScatterFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("aggregate"), AggregateFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("single_block"), SingleBlockFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("growing_plant"), GrowingPlantFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("multiface"), MultifaceFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("multipart_block_column"),
            MultipartBlockColumnFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("partially_exposed_blob"),
            PartiallyExposedBlobFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("conditional_list"), ConditionalListFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("search"), SearchFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("scan_surface"), ScanSurfaceFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("fossil"), FossilFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("tree"), TreeFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("structure_template"),
            StructureTemplateFeature.CODEC);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, McAddon.id("cave_carver"), CaveCarverFeature.CODEC);
        Registry.register(BuiltInRegistries.PLACEMENT_MODIFIER_TYPE, McAddon.id("scatter"), ScatterPlacement.CODEC);
        Registry.register(BuiltInRegistries.PLACEMENT_MODIFIER_TYPE, McAddon.id("height_difference"),
            HeightDifferencePlacement.CODEC);
        *///?} else {
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("scatter"),
            new Placing<>(ScatterFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("aggregate"),
            new Placing<>(AggregateFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("single_block"),
            new Placing<>(SingleBlockFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("growing_plant"),
            new Placing<>(GrowingPlantFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("multiface"),
            new Placing<>(MultifaceFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("multipart_block_column"),
            new Placing<>(MultipartBlockColumnFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("partially_exposed_blob"),
            new Placing<>(PartiallyExposedBlobFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("conditional_list"),
            new Placing<>(ConditionalListFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("search"),
            new Placing<>(SearchFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("scan_surface"),
            new Placing<>(ScanSurfaceFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("fossil"),
            new Placing<>(FossilFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("tree"),
            new Placing<>(TreeFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("structure_template"),
            new Placing<>(StructureTemplateFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.FEATURE, McAddon.id("cave_carver"),
            new Placing<>(CaveCarverFeature.CODEC.codec()));
        Registry.register(BuiltInRegistries.PLACEMENT_MODIFIER_TYPE, McAddon.id("scatter"), ScatterPlacement.TYPE);
        Registry.register(BuiltInRegistries.PLACEMENT_MODIFIER_TYPE, McAddon.id("height_difference"),
            HeightDifferencePlacement.TYPE);
        //?}
        Registry.register(BuiltInRegistries.TREE_DECORATOR_TYPE, McAddon.id("decoration"), TreeDecoration.TYPE);
        Registry.register(BuiltInRegistries.TREE_DECORATOR_TYPE, McAddon.id("base_cluster"), BaseCluster.TYPE);
        Registry.register(BuiltInRegistries.TRUNK_PLACER_TYPE, McAddon.id("leaning_trunk_placer"),
            LeaningTrunkPlacer.TYPE);
    }

    //? if <26.3 {
    /** A configuration that places itself, which is what each of this mod's features is. */
    public interface Config extends net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration {
        boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin);
    }

    private static final class Placing<C extends Config>
        extends net.minecraft.world.level.levelgen.feature.Feature<C> {
        Placing(com.mojang.serialization.Codec<C> codec) {
            super(codec);
        }

        @Override
        public boolean place(net.minecraft.world.level.levelgen.feature.FeaturePlaceContext<C> context) {
            return context.config().place(context.level(), context.chunkGenerator(), context.random(),
                context.origin());
        }
    }
    //?}
}
