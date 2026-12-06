package at.ioexception.mcaddon.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * Bedrock's `minecraft:scan_surface`: the feature it names, placed once on the surface of every
 * block column of the chunk holding the position it is given. The surface is the first air above
 * the highest block that is not air. It succeeds when one of those placements does.
 */
//? if >=26.3 {
/*public record ScanSurfaceFeature(Holder<PlacedFeature> placesFeature)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record ScanSurfaceFeature(Holder<PlacedFeature> placesFeature)
    implements BedrockFeatures.Config {
//?}
    public static final MapCodec<ScanSurfaceFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            PlacedFeature.CODEC.fieldOf("places_feature").forGetter(ScanSurfaceFeature::placesFeature))
        .apply(instance, ScanSurfaceFeature::new));

    public MapCodec<ScanSurfaceFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        ChunkPos chunk = ChunkPos.containing(origin);
        boolean placed = false;
        for (int x = chunk.getMinBlockX(); x <= chunk.getMaxBlockX(); x++) {
            for (int z = chunk.getMinBlockZ(); z <= chunk.getMaxBlockZ(); z++) {
                BlockPos surface = new BlockPos(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), z);
                placed |= placesFeature.value().place(level, generator, random, surface);
            }
        }
        return placed;
    }
}
