package at.ioexception.mcaddon.worldgen;

import at.ioexception.mcaddon.platform.PlatformWorldgen;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.AlwaysTrueTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockRotProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.ProcessorRule;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.List;

/**
 * Bedrock's `minecraft:fossil_feature`: one of the skulls and spines both editions share, turned at
 * random and set down with the position it is given at the middle of its floor. Nine in ten of its
 * bones are placed, and one in ten blocks of its overlay, of `ore_block`.
 *
 * The bones are Java's own `fossil/` templates and their `_coal` overlays. Java buries its fossil
 * under the surface itself, where Bedrock places it where the feature rule put it, so this feature
 * places them at the position given. It refuses a spot where more than `max_empty_corners` of the
 * eight corners of its box are air or a liquid.
 */
//? if >=26.3 {
/*public record FossilFeature(BlockState ore, int maxEmptyCorners)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record FossilFeature(BlockState ore, int maxEmptyCorners)
    implements BedrockFeatures.Config {
//?}
    public static final MapCodec<FossilFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            BlockState.CODEC.fieldOf("ore").forGetter(FossilFeature::ore),
            Codec.intRange(0, 8).optionalFieldOf("max_empty_corners", 4).forGetter(FossilFeature::maxEmptyCorners))
        .apply(instance, FossilFeature::new));

    private static final List<String> SHAPES = List.of("spine_1", "spine_2", "spine_3", "spine_4", "skull_1",
        "skull_2", "skull_3", "skull_4");

    public MapCodec<FossilFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        String shape = SHAPES.get(random.nextInt(SHAPES.size()));
        Rotation rotation = Rotation.getRandom(random);
        StructureTemplateManager templates = PlatformWorldgen.structureTemplates(level.getLevel().getServer());
        //? if >=26.4 {
        /*StructureTemplate bones = templates.getOrEmpty(Identifier.withDefaultNamespace("fossil/" + shape));
        StructureTemplate overlay = templates.getOrEmpty(Identifier.withDefaultNamespace("fossil/" + shape + "_coal"));
        *///?} else {
        StructureTemplate bones = templates.getOrCreate(Identifier.withDefaultNamespace("fossil/" + shape));
        StructureTemplate overlay = templates.getOrCreate(Identifier.withDefaultNamespace("fossil/" + shape + "_coal"));
        //?}

        Vec3i size = bones.getSize(rotation);
        BlockPos corner = bones.getZeroPositionWithTransform(origin.offset(-size.getX() / 2, 0, -size.getZ() / 2),
            Mirror.NONE, rotation);
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(rotation);
        if (emptyCorners(level, bones.getBoundingBox(settings, corner)) > maxEmptyCorners) return false;

        settings.addProcessor(new BlockRotProcessor(0.9f));
        bones.placeInWorld(level, corner, corner, settings, random, 4);

        StructurePlaceSettings ores = new StructurePlaceSettings().setRotation(rotation);
        ores.addProcessor(new RuleProcessor(List.of(
            new ProcessorRule(new BlockMatchTest(Blocks.COAL_ORE), AlwaysTrueTest.INSTANCE, ore))));
        ores.addProcessor(new BlockRotProcessor(0.1f));
        overlay.placeInWorld(level, corner, corner, ores, random, 4);
        return true;
    }

    private static int emptyCorners(WorldGenLevel level, BoundingBox box) {
        int empty = 0;
        for (int x : new int[] {box.minX(), box.maxX()}) {
            for (int y : new int[] {box.minY(), box.maxY()}) {
                for (int z : new int[] {box.minZ(), box.maxZ()}) {
                    BlockState state = level.getBlockState(new BlockPos(x, y, z));
                    if (state.isAir() || !state.getFluidState().isEmpty()) empty++;
                }
            }
        }
        return empty;
    }
}
