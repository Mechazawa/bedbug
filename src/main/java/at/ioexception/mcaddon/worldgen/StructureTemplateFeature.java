package at.ioexception.mcaddon.worldgen;

import at.ioexception.mcaddon.mixin.StructureTemplateAccessor;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformWorldgen;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Bedrock's `minecraft:structure_template_feature`: a structure a behaviour pack ships, placed
 * where its constraints hold at the nearest spot within `adjustment_radius` across the ground.
 *
 * The structure is looked up as the feature places, because the pack structures go into the world's
 * template manager once the server has started. A facing turns the structure clockwise about its
 * origin corner, south being no turn, or about its middle under `rotate_around_center`, and the
 * layer `ground_level` names lands on the height the feature is given.
 */
//? if >=26.3 {
/*public record StructureTemplateFeature(Identifier structure, int adjustmentRadius, Optional<Rotation> facing,
    boolean rotateAroundCenter, int groundLevel, Constraints constraints)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record StructureTemplateFeature(Identifier structure, int adjustmentRadius, Optional<Rotation> facing,
    boolean rotateAroundCenter, int groundLevel, Constraints constraints)
    implements BedrockFeatures.Config {
//?}
    public static final MapCodec<StructureTemplateFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance
        .group(
            Identifier.CODEC.fieldOf("structure").forGetter(StructureTemplateFeature::structure),
            Codec.intRange(0, 16).optionalFieldOf("adjustment_radius", 0)
                .forGetter(StructureTemplateFeature::adjustmentRadius),
            Rotation.CODEC.optionalFieldOf("facing").forGetter(StructureTemplateFeature::facing),
            Codec.BOOL.optionalFieldOf("rotate_around_center", false)
                .forGetter(StructureTemplateFeature::rotateAroundCenter),
            Codec.INT.optionalFieldOf("ground_level", 0).forGetter(StructureTemplateFeature::groundLevel),
            Constraints.CODEC.optionalFieldOf("constraints", Constraints.NONE)
                .forGetter(StructureTemplateFeature::constraints))
        .apply(instance, StructureTemplateFeature::new));

    public MapCodec<StructureTemplateFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        Optional<StructureTemplate> found = PlatformWorldgen.structureTemplates(level.getLevel().getServer())
            .get(structure);
        if (found.isEmpty()) {
            GapReport.current().undeclared("structure " + structure);
            return false;
        }
        StructureTemplate template = found.get();
        List<StructureTemplate.Palette> palettes = ((StructureTemplateAccessor) template).mcaddon$palettes();
        Vec3i size = template.getSize();
        if (palettes.isEmpty() || size.getY() < 1) return false;

        // A feature may write into its own chunk and the ring of chunks around it, as Java's fossil does.
        ChunkPos chunk = ChunkPos.containing(origin);
        BoundingBox writable = new BoundingBox(chunk.getMinBlockX() - 16, level.getMinY(), chunk.getMinBlockZ() - 16,
            chunk.getMaxBlockX() + 16, level.getMaxY(), chunk.getMaxBlockZ() + 16);
        BlockPos pivot = rotateAroundCenter ? new BlockPos(size.getX() / 2, 0, size.getZ() / 2) : BlockPos.ZERO;
        StructurePlaceSettings settings = new StructurePlaceSettings()
            .setRotation(facing.orElseGet(() -> Rotation.getRandom(random)))
            .setRotationPivot(pivot)
            .setBoundingBox(writable)
            .addProcessor(new BlockIgnoreProcessor(List.of(Blocks.STRUCTURE_VOID)));
        PlatformWorldgen.keepLiquids(settings, false);

        int ground = Math.clamp(groundLevel, 0, size.getY() - 1);
        for (BlockPos offset : searchOrder(adjustmentRadius)) {
            BlockPos at = origin.offset(offset.getX() - pivot.getX(), -ground, offset.getZ() - pivot.getZ());
            List<Cell> cells = settings.getRandomPalette(palettes, at).blocks().stream()
                .filter(info -> !info.state().is(Blocks.STRUCTURE_VOID))
                .map(info -> new Cell(StructureTemplate.calculateRelativePosition(settings, info.pos()).offset(at),
                    info.state(), info.pos().getY()))
                .filter(cell -> writable.isInside(cell.at()))
                .toList();
            if (!constraints.allow(level, cells, ground, size.getY() - 1, template.getBoundingBox(settings, at),
                origin.getY(), writable)) {
                continue;
            }
            return template.placeInWorld(level, at, at, settings, random, Block.UPDATE_CLIENTS);
        }
        return false;
    }

    /**
     * Every offset across the ground within the radius, nearest first. Offsets at the same distance
     * keep the order of a walk along x, then z, from the most negative corner.
     */
    private static List<BlockPos> searchOrder(int radius) {
        List<BlockPos> offsets = new ArrayList<>();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (x * x + z * z <= radius * radius) offsets.add(new BlockPos(x, 0, z));
            }
        }
        offsets.sort(Comparator.comparingInt(offset -> offset.getX() * offset.getX() + offset.getZ() * offset.getZ()));
        return offsets;
    }

    /** A block of the structure where it would land, and the layer of the structure it belongs to. */
    record Cell(BlockPos at, BlockState state, int layer) {
    }

    /**
     * What has to hold where the structure would land, each read off the world before it is placed.
     *
     * @param leveled the most the ground beside the structure may stand above or below it, when the
     *     pack asks for level ground
     */
    public record Constraints(boolean grounded, boolean unburied, Optional<Integer> leveled,
        Optional<Intersection> intersection) {
        static final Constraints NONE = new Constraints(false, false, Optional.empty(), Optional.empty());

        static final Codec<Constraints> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.optionalFieldOf("grounded", false).forGetter(Constraints::grounded),
                Codec.BOOL.optionalFieldOf("unburied", false).forGetter(Constraints::unburied),
                Codec.intRange(0, 8).optionalFieldOf("leveled").forGetter(Constraints::leveled),
                Intersection.CODEC.optionalFieldOf("block_intersection").forGetter(Constraints::intersection))
            .apply(instance, Constraints::new));

        boolean allow(WorldGenLevel level, List<Cell> cells, int groundLayer, int topLayer, BoundingBox footprint,
            int groundY, BoundingBox writable) {
            for (Cell cell : cells) {
                if (intersection.isPresent() && !intersection.get().allows(level, cell)) return false;
                if (cell.state().isAir()) continue;

                if (grounded && cell.layer() == groundLayer) {
                    BlockState below = level.getBlockState(cell.at().below());
                    if (below.isAir() || below.getBlock() instanceof LiquidBlock) return false;
                }
                if (unburied && cell.layer() == topLayer && !level.getBlockState(cell.at().above()).isAir()) {
                    return false;
                }
            }
            return leveled.isEmpty() || level(level, footprint, groundY, leveled.get(), writable);
        }

        /**
         * Whether the ground stands within `steepness` of the structure's ground level halfway along
         * each side of its footprint, ground being a solid block with a block that is not solid on
         * top. The highest such ground within reach of each sample is the one measured.
         */
        private static boolean level(WorldGenLevel level, BoundingBox footprint, int groundY, int steepness,
            BoundingBox writable) {
            int middleX = footprint.minX() + (footprint.getXSpan() - 1) / 2;
            int middleZ = footprint.minZ() + (footprint.getZSpan() - 1) / 2;
            List<BlockPos> samples = List.of(new BlockPos(middleX, groundY, footprint.minZ()),
                new BlockPos(middleX, groundY, footprint.maxZ()), new BlockPos(footprint.minX(), groundY, middleZ),
                new BlockPos(footprint.maxX(), groundY, middleZ));
            return samples.stream().filter(writable::isInside).allMatch(sample -> {
                for (int above = steepness; above >= -steepness; above--) {
                    BlockPos top = sample.above(above);
                    if (level.getBlockState(top.below()).isSolid() && !level.getBlockState(top).isSolid()) return true;
                }
                return false;
            });
        }
    }

    /**
     * The blocks the structure may land on. Every block of the structure is checked, air included, or
     * only those that block motion when the pack asks for that.
     */
    public record Intersection(List<SingleBlockFeature.StateMatch> allowed, boolean motionBlockingOnly) {
        static final Codec<Intersection> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                SingleBlockFeature.StateMatch.CODEC.listOf().fieldOf("allowed").forGetter(Intersection::allowed),
                Codec.BOOL.optionalFieldOf("motion_blocking_only", false).forGetter(Intersection::motionBlockingOnly))
            .apply(instance, Intersection::new));

        boolean allows(WorldGenLevel level, Cell cell) {
            if (motionBlockingOnly && !Platform.blocksMotion(cell.state())) return true;
            BlockState there = level.getBlockState(cell.at());
            return allowed.stream().anyMatch(match -> match.matches(there));
        }
    }
}
