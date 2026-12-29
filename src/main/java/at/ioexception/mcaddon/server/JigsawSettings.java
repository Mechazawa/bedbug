package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.platform.PlatformWorldgen;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.Optional;

/**
 * The words Bedrock's `place jigsaw` and `place structure` take after the position. A word the line
 * leaves out takes Bedrock's value, {@link #BEDROCK}. Java's shorter forms drop a jigsaw's blocks, keep
 * its entities and waterlog what a piece puts into water, which is {@link #JAVA}.
 */
public record JigsawSettings(boolean keepJigsaws, boolean includeEntities, boolean waterlog) {
    public static final JigsawSettings JAVA = new JigsawSettings(false, true, true);
    public static final JigsawSettings BEDROCK = new JigsawSettings(false, false, true);

    /**
     * Java's `place jigsaw` with these settings. False when nothing fits at that position.
     */
    public boolean placeJigsaw(ServerLevel level,
        net.minecraft.core.Holder<net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool> pool,
        Identifier target, int depth, net.minecraft.core.BlockPos at) {
        return place(level, pool, Optional.of(target), depth, at, false, Optional.empty(), null);
    }

    /**
     * A jigsaw structure placed from its own definition with these settings. Its start height is
     * sampled at the position's column unless `ignoreStartHeight` puts the start at the position's
     * own height, which also drops the heightmap projection. False when nothing fits there.
     */
    public boolean placeStructure(ServerLevel level,
        net.minecraft.world.level.levelgen.structure.structures.JigsawStructure structure,
        net.minecraft.core.BlockPos at, boolean ignoreStartHeight) {
        var fields = (at.ioexception.mcaddon.mixin.JigsawStructureAccessor) (Object) structure;
        var generator = level.getChunkSource().getGenerator();
        var start = ignoreStartHeight ? at : at.atY(fields.mcaddon$startHeight().sample(level.getRandom(),
            //? if >=26.4 {
            /*net.minecraft.world.level.levelgen.VerticalAnchor.Context.from(generator, level)));
            *///?} else {
            new net.minecraft.world.level.levelgen.WorldGenerationContext(generator, level)));
            //?}
        return place(level, fields.mcaddon$startPool(), fields.mcaddon$startJigsawName(), fields.mcaddon$maxDepth(),
            start, fields.mcaddon$useExpansionHack(),
            ignoreStartHeight ? Optional.empty() : fields.mcaddon$projectStartToHeightmap(), structure);
    }

    /**
     * Builds the pieces of a jigsaw and places them, counting the entities the pieces bring along as
     * new when they were not standing in the area beforehand. A null `from` is a pool placed on its
     * own, which has no structure definition to take the limits from.
     */
    private boolean place(ServerLevel level,
        net.minecraft.core.Holder<net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool> pool,
        Optional<Identifier> target, int depth, net.minecraft.core.BlockPos start, boolean expansionHack,
        Optional<net.minecraft.world.level.levelgen.Heightmap.Types> project,
        net.minecraft.world.level.levelgen.structure.structures.JigsawStructure from) {
        net.minecraft.world.level.chunk.ChunkGenerator generator = level.getChunkSource().getGenerator();
        net.minecraft.world.level.levelgen.RandomState random = level.getChunkSource().randomState();
        net.minecraft.world.level.levelgen.structure.Structure.GenerationContext context =
            new net.minecraft.world.level.levelgen.structure.Structure.GenerationContext(level.registryAccess(),
                //? if >=26.3 {
                /*generator, generator.getBiomeSource(),
                random.createClimateSampler(
                    net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED),
                random,
                *///?} else {
                generator, generator.getBiomeSource(), random,
                //?}
                PlatformWorldgen.structureTemplates(level.getServer()), level.getSeed(),
                new net.minecraft.world.level.ChunkPos(start.getX() >> 4, start.getZ() >> 4), level, biome -> true);
        var fields = (at.ioexception.mcaddon.mixin.JigsawStructureAccessor) (Object) from;
        Optional<net.minecraft.world.level.levelgen.structure.Structure.GenerationStub> stub;
        //? if >=1.21 {
        var liquid = waterlog
            ? net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings.APPLY_WATERLOGGING
            : net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings.IGNORE_WATERLOGGING;
        //? if >=26 {
        var maxDistance = from == null
            ? new net.minecraft.world.level.levelgen.structure.structures.JigsawStructure.MaxDistance(128)
            : fields.mcaddon$maxDistanceFromCenter();
        //?} else {
        /*int maxDistance = from == null ? 128 : fields.mcaddon$maxDistanceFromCenter();
        *///?}
        var aliases = from == null
            ? net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasLookup.EMPTY
            : net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasLookup.create(
                fields.mcaddon$poolAliases(), start, level.getSeed());
        var padding = from == null
            ? net.minecraft.world.level.levelgen.structure.structures.JigsawStructure.DEFAULT_DIMENSION_PADDING
            : fields.mcaddon$dimensionPadding();
        stub = net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement.addPieces(context, pool, target,
            depth, start, expansionHack, project, maxDistance, aliases, padding, liquid);
        //?} else {
        /*int maxDistance = from == null ? 128 : fields.mcaddon$maxDistanceFromCenter();
        stub = net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement.addPieces(context, pool, target,
            depth, start, expansionHack, project, maxDistance);
        *///?}
        if (stub.isEmpty()) return false;

        var pieces = stub.get().getPiecesBuilder().build();
        var area = net.minecraft.world.phys.AABB.of(pieces.calculateBoundingBox());
        java.util.Set<Entity> before = new java.util.HashSet<>(level.getEntities((Entity) null, area, entity -> true));
        pieces.pieces().stream()
            .filter(net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece.class::isInstance)
            .map(net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece.class::cast)
            .forEach(piece -> piece.place(level, level.structureManager(), generator, level.getRandom(),
                net.minecraft.world.level.levelgen.structure.BoundingBox.infinite(), start, keepJigsaws));
        if (!includeEntities) {
            level.getEntities((Entity) null, area,
                entity -> !before.contains(entity) && !(entity instanceof net.minecraft.world.entity.player.Player))
                .forEach(Entity::discard);
        }
        return true;
    }
}
